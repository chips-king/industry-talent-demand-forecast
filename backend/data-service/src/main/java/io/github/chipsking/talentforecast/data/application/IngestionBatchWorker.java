package io.github.chipsking.talentforecast.data.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.data.domain.ApiException;
import io.github.chipsking.talentforecast.data.domain.FileStoragePort;
import io.github.chipsking.talentforecast.data.domain.RecruitmentFieldParser;
import io.github.chipsking.talentforecast.data.domain.TransientIngestionException;
import io.github.chipsking.talentforecast.data.infrastructure.excel.PoiSaxWorkbookReader;
import io.github.chipsking.talentforecast.data.infrastructure.mq.CrossServiceAuditPublisher;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.CatalogMapper;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.IngestionMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 采集与导入批次执行器（支持 500 行流式事务分批、HTML 清洗、长三角准入与 15 分钟僵尸任务接管）。
 */
@Component
public class IngestionBatchWorker {

    private static final ZoneOffset CHINA_OFFSET = ZoneOffset.ofHours(8);

    private final IngestionMapper ingestionMapper;
    private final CatalogMapper catalogMapper;
    private final FileStoragePort fileStoragePort;
    private final PoiSaxWorkbookReader workbookReader;
    private final CrossServiceAuditPublisher auditPublisher;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate txTemplate;
    private final RestTemplate restTemplate;
    private final StringRedisTemplate redisTemplate;

    public IngestionBatchWorker(IngestionMapper ingestionMapper,
                                CatalogMapper catalogMapper,
                                FileStoragePort fileStoragePort,
                                PoiSaxWorkbookReader workbookReader,
                                CrossServiceAuditPublisher auditPublisher,
                                ObjectMapper objectMapper,
                                PlatformTransactionManager transactionManager,
                                StringRedisTemplate redisTemplate) {
        this.ingestionMapper = ingestionMapper;
        this.catalogMapper = catalogMapper;
        this.fileStoragePort = fileStoragePort;
        this.workbookReader = workbookReader;
        this.auditPublisher = auditPublisher;
        this.objectMapper = objectMapper;
        this.txTemplate = new TransactionTemplate(transactionManager);
        this.redisTemplate = redisTemplate;

        SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
        rf.setConnectTimeout(3000);
        rf.setReadTimeout(10000);
        this.restTemplate = new RestTemplate(rf);
    }

    public void executeBatch(long batchId, String requestId) {
        LocalDateTime claimedStartedAt = LocalDateTime.now(CHINA_OFFSET).truncatedTo(ChronoUnit.MILLIS);
        int claimed = ingestionMapper.claimBatchForExecution(batchId, claimedStartedAt);
        if (claimed == 0) {
            return;
        }

        IngestionMapper.BatchRow batch = ingestionMapper.findBatchById(batchId);
        CatalogMapper.IngestionTaskRow task = catalogMapper.findIngestionTaskById(batch.taskId());
        if (task == null) {
            ingestionMapper.completeBatchFailed(
                    batchId, claimedStartedAt, "TASK_NOT_FOUND", "关联采集任务不存在",
                    LocalDateTime.now(CHINA_OFFSET), 0, 0, 0);
            return;
        }

        BatchRuntimeContext ctx = buildRuntimeContext(task.sourceId(), batchId);
        AtomicInteger totalCounter = new AtomicInteger(0);
        AtomicInteger processedCounter = new AtomicInteger(0);
        AtomicInteger failedCounter = new AtomicInteger(0);

        try {
            String inputRef = batch.inputRef();
            if (inputRef.startsWith("local://")) {
                processLocalFile(inputRef.substring("local://".length()), batchId, claimedStartedAt,
                        ctx, totalCounter, processedCounter, failedCounter);
            } else if (inputRef.startsWith("manual://")) {
                processManualFile(inputRef.substring("manual://".length()), batchId, claimedStartedAt,
                        ctx, totalCounter, processedCounter, failedCounter);
            } else if (inputRef.startsWith("api://")) {
                String nextCursor = processApiConnector(inputRef.substring("api://".length()), task, batchId,
                        claimedStartedAt, ctx, totalCounter, processedCounter, failedCounter);
                if (nextCursor != null && !nextCursor.isBlank()) {
                    ingestionMapper.updateTaskCursor(task.id(), nextCursor);
                }
            } else {
                throw new ApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY,
                        "UNSUPPORTED_INPUT_REF", "不支持的批次输入位置: " + inputRef);
            }

            ingestionMapper.completeBatchSucceeded(
                    batchId,
                    claimedStartedAt,
                    LocalDateTime.now(CHINA_OFFSET),
                    totalCounter.get(),
                    processedCounter.get(),
                    failedCounter.get()
            );
            try {
                redisTemplate.opsForValue().increment(SkillExtractionService.DASHBOARD_CACHE_VERSION_KEY);
            } catch (Exception ignored) {
            }
            auditPublisher.publish(null, "INGESTION_BATCH_SUCCEEDED", "batch:" + batchId, "SUCCESS",
                    "requestId=" + requestId + ", total=" + totalCounter.get(), false);
        } catch (TransientIngestionException ex) {
            ingestionMapper.rollbackBatchToQueued(batchId, claimedStartedAt);
            throw ex;
        } catch (ApiException ex) {
            ingestionMapper.completeBatchFailed(
                    batchId, claimedStartedAt, ex.getErrorCode(), ex.getMessage(),
                    LocalDateTime.now(CHINA_OFFSET), totalCounter.get(), processedCounter.get(), failedCounter.get()
            );
            auditPublisher.publish(null, "INGESTION_BATCH_FAILED", "batch:" + batchId, "FAILURE",
                    ex.getErrorCode() + ":" + ex.getMessage(), false);
        } catch (Exception ex) {
            ingestionMapper.completeBatchFailed(
                    batchId, claimedStartedAt, "INGESTION_FAILED", truncate(ex.getMessage(), 500),
                    LocalDateTime.now(CHINA_OFFSET), totalCounter.get(), processedCounter.get(), failedCounter.get()
            );
            auditPublisher.publish(null, "INGESTION_BATCH_FAILED", "batch:" + batchId, "FAILURE",
                    truncate(ex.getMessage(), 500), false);
        }
    }

    private void processLocalFile(String relPath,
                                  long batchId,
                                  LocalDateTime claimedStartedAt,
                                  BatchRuntimeContext ctx,
                                  AtomicInteger totalCounter,
                                  AtomicInteger processedCounter,
                                  AtomicInteger failedCounter) throws Exception {
        String lower = relPath.toLowerCase(Locale.ROOT);
        try (InputStream is = fileStoragePort.openStream(relPath)) {
            if (lower.endsWith(".csv")) {
                workbookReader.streamCsv(is, relPath, chunk ->
                        persistChunk(chunk, batchId, claimedStartedAt, ctx, totalCounter, processedCounter, failedCounter));
            } else {
                workbookReader.streamXlsx(is, relPath, chunk ->
                        persistChunk(chunk, batchId, claimedStartedAt, ctx, totalCounter, processedCounter, failedCounter));
            }
        }
    }

    private void processManualFile(String relPath,
                                   long batchId,
                                   LocalDateTime claimedStartedAt,
                                   BatchRuntimeContext ctx,
                                   AtomicInteger totalCounter,
                                   AtomicInteger processedCounter,
                                   AtomicInteger failedCounter) throws Exception {
        JsonNode root = objectMapper.readTree(fileStoragePort.readBytes(relPath));
        String originRef = root.path("originRef").asText("");
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("enterpriseName", root.path("enterpriseName").asText(""));
        fields.put("originalJobName", root.path("originalJobName").asText(""));
        fields.put("jobDescription", root.path("jobDescription").asText(""));
        fields.put("cityName", root.path("cityName").asText(""));
        fields.put("publishedDate", root.path("publishedDate").asText(""));
        fields.put("industryName", root.path("industryName").asText(""));
        fields.put("education", root.path("education").asText(""));
        fields.put("experience", root.path("experience").asText(""));
        fields.put("salaryMin", root.hasNonNull("salaryMin") ? root.get("salaryMin").asText() : "");
        fields.put("salaryMax", root.hasNonNull("salaryMax") ? root.get("salaryMax").asText() : "");
        fields.put("salaryText", root.path("salaryText").asText(""));
        fields.put("nativeId", root.path("sourceRecordKey").asText(""));

        persistChunk(
                List.of(new PoiSaxWorkbookReader.RawRow(originRef, fields)),
                batchId, claimedStartedAt, ctx, totalCounter, processedCounter, failedCounter
        );
    }

    private String processApiConnector(String relPath,
                                       CatalogMapper.IngestionTaskRow task,
                                       long batchId,
                                       LocalDateTime claimedStartedAt,
                                       BatchRuntimeContext ctx,
                                       AtomicInteger totalCounter,
                                       AtomicInteger processedCounter,
                                       AtomicInteger failedCounter) throws Exception {
        JsonNode descriptor = objectMapper.readTree(fileStoragePort.readBytes(relPath));
        String endpointUrl = descriptor.path("endpointUrl").asText("");
        String cursorParam = task.incrementalCursor();
        String url = endpointUrl;
        if (cursorParam != null && !cursorParam.isBlank()) {
            url += (url.contains("?") ? "&" : "?") + "cursor=" + cursorParam;
        }

        ResponseEntity<JsonNode> resp;
        try {
            resp = restTemplate.getForEntity(url, JsonNode.class);
        } catch (HttpServerErrorException | ResourceAccessException ex) {
            throw new TransientIngestionException("上游数据接口暂不可用，等待重投重试", ex);
        }

        if (!resp.getStatusCode().is2xxSuccessful() || resp.getBody() == null) {
            throw new ApiException(org.springframework.http.HttpStatus.BAD_GATEWAY, "UPSTREAM_INVALID_RESPONSE", "上游接口返回异常状态");
        }
        JsonNode body = resp.getBody();
        JsonNode items = body.path("items");
        if (!items.isArray()) {
            throw new ApiException(org.springframework.http.HttpStatus.BAD_GATEWAY, "UPSTREAM_INVALID_PAYLOAD", "上游接口缺少 items 数组");
        }

        List<PoiSaxWorkbookReader.RawRow> buffer = new ArrayList<>(PoiSaxWorkbookReader.STREAM_BATCH_SIZE);
        int idx = 0;
        for (JsonNode item : items) {
            idx++;
            Map<String, String> fields = new LinkedHashMap<>();
            fields.put("nativeId", item.path("sourceRecordKey").asText(""));
            fields.put("enterpriseName", item.path("enterpriseName").asText(""));
            fields.put("originalJobName", item.path("originalJobName").asText(""));
            fields.put("jobDescription", item.path("jobDescription").asText(""));
            fields.put("cityName", item.path("cityName").asText(""));
            fields.put("publishedDate", item.path("publishedDate").asText(""));
            fields.put("industryName", item.path("industryName").asText(""));
            fields.put("education", item.path("education").asText(""));
            fields.put("experience", item.path("experience").asText(""));
            fields.put("salaryMin", item.hasNonNull("salaryMin") ? item.get("salaryMin").asText() : "");
            fields.put("salaryMax", item.hasNonNull("salaryMax") ? item.get("salaryMax").asText() : "");
            fields.put("salaryText", item.path("salaryText").asText(""));
            String origin = url + "#item:" + idx;
            buffer.add(new PoiSaxWorkbookReader.RawRow(origin, fields));
            if (buffer.size() >= PoiSaxWorkbookReader.STREAM_BATCH_SIZE) {
                persistChunk(buffer, batchId, claimedStartedAt, ctx, totalCounter, processedCounter, failedCounter);
                buffer.clear();
            }
        }
        if (!buffer.isEmpty()) {
            persistChunk(buffer, batchId, claimedStartedAt, ctx, totalCounter, processedCounter, failedCounter);
        }
        return body.path("nextCursor").isMissingNode() || body.path("nextCursor").isNull()
                ? null
                : body.path("nextCursor").asText();
    }

    private void persistChunk(List<PoiSaxWorkbookReader.RawRow> chunk,
                              long batchId,
                              LocalDateTime claimedStartedAt,
                              BatchRuntimeContext ctx,
                              AtomicInteger totalCounter,
                              AtomicInteger processedCounter,
                              AtomicInteger failedCounter) {
        txTemplate.executeWithoutResult(status -> {
            LocalDateTime collectedAt = LocalDateTime.now(CHINA_OFFSET);
            for (PoiSaxWorkbookReader.RawRow raw : chunk) {
                totalCounter.incrementAndGet();
                Map<String, String> f = raw.fields();
                String jobName = firstNonBlank(f, "招聘岗位", "岗位", "职位名称", "originalJobName");
                String enterpriseName = firstNonBlank(f, "企业名称", "公司名称", "企业", "enterpriseName");
                String rawCity = firstNonBlank(f, "工作城市", "城市", "工作地点", "cityName");
                String rawDesc = firstNonBlank(f, "职位描述", "岗位职责", "岗位描述", "jobDescription");
                String rawEdu = firstNonBlank(f, "学历要求", "学历", "education");
                String rawExp = firstNonBlank(f, "要求经验", "工作经验", "经验", "experience");
                String rawDate = firstNonBlank(f, "招聘发布日期", "发布日期", "发布时间", "publishedDate");
                String rawIndustry = firstNonBlank(f, "初级分类", "行业", "行业类别", "industryName");
                String rawSalaryMin = firstNonBlank(f, "最低月薪", "salaryMin");
                String rawSalaryMax = firstNonBlank(f, "最高月薪", "salaryMax");
                String rawSalaryText = firstNonBlank(f, "薪资", "月薪", "salaryText");
                String rawVacancy = firstNonBlank(f, "招聘人数", "vacancyCount");
                String nativeId = firstNonBlank(f, "原生ID", "职位ID", "id", "nativeId", "sourceRecordKey");

                String originRef = raw.originRef();
                byte[] sourceIdentity = RecruitmentFieldParser.sha256(
                        (nativeId != null && !nativeId.isBlank()) ? "id:" + nativeId : "origin:" + originRef
                );
                String rawJson;
                try {
                    rawJson = objectMapper.writeValueAsString(f);
                } catch (Exception ex) {
                    rawJson = "{}";
                }
                byte[] contentHash = RecruitmentFieldParser.sha256(rawJson);

                IngestionMapper.NewSourceRecordRow sr = new IngestionMapper.NewSourceRecordRow(
                        ctx.sourceId(), batchId, collectedAt, originRef, sourceIdentity, contentHash, rawJson
                );
                int inserted = ingestionMapper.insertSourceRecordIgnore(sr);
                if (inserted == 0 || sr.getId() == null) {
                    // Duplicate version already imported -> zero duplicate business writes
                    processedCounter.incrementAndGet();
                    continue;
                }
                long sourceRecordId = sr.getId();

                // Check YRD region & IT service admission
                List<Long> matchedRegionIds = matchYrdRegionIds(rawCity, ctx.cityNameToRegionId());
                if (matchedRegionIds.isEmpty()) {
                    ingestionMapper.insertQualityEvent(
                            sourceRecordId, null, "OUT_OF_SCOPE_REGION", "ISOLATED",
                            null, "地区不在首期长三角苏浙沪皖范围: " + nullToDash(rawCity), collectedAt
                    );
                    processedCounter.incrementAndGet();
                    continue;
                }
                if (!RecruitmentFieldParser.isItServiceIndustry(rawIndustry)) {
                    ingestionMapper.insertQualityEvent(
                            sourceRecordId, null, "OUT_OF_SCOPE_INDUSTRY", "ISOLATED",
                            null, "行业不在软件和信息技术服务业范围: " + nullToDash(rawIndustry), collectedAt
                    );
                    processedCounter.incrementAndGet();
                    continue;
                }
                if (jobName == null || jobName.isBlank()) {
                    ingestionMapper.insertQualityEvent(
                            sourceRecordId, null, "MISSING_REQUIRED", "REJECTED",
                            null, "缺少必填岗位名称", collectedAt
                    );
                    failedCounter.incrementAndGet();
                    continue;
                }

                Long enterpriseId = resolveEnterpriseId(enterpriseName, originRef, ctx.enterpriseCache());
                Long standardJobId = resolveStandardJobId(jobName, ctx.standardJobCache());
                String cleanedDesc = RecruitmentFieldParser.cleanJobDescription(rawDesc);
                RecruitmentFieldParser.ParsedPublication pub = RecruitmentFieldParser.parsePublicationDate(rawDate);
                RecruitmentFieldParser.SalaryRange salary = RecruitmentFieldParser.parseSalary(
                        parsePositiveInt(rawSalaryMin), parsePositiveInt(rawSalaryMax), rawSalaryText
                );
                String eduCode = RecruitmentFieldParser.mapEducationCode(rawEdu);
                String expCode = RecruitmentFieldParser.mapExperienceCode(rawExp);
                Integer vacancyCount = parsePositiveInt(rawVacancy);

                String resolvedSalaryText = rawSalaryText != null ? rawSalaryText
                        : (salary.min() != null || salary.max() != null
                        ? (nullToEmpty(salary.min()) + "-" + nullToEmpty(salary.max())) : null);

                IngestionMapper.NewPostingRow posting = new IngestionMapper.NewPostingRow(
                        enterpriseId,
                        standardJobId,
                        truncate(jobName, 255),
                        cleanedDesc,
                        truncate(rawEdu, 255),
                        truncate(rawExp, 255),
                        truncate(resolvedSalaryText, 255),
                        vacancyCount,
                        pub.publishedDate(),
                        pub.publishedAt(),
                        salary.min(),
                        salary.max(),
                        eduCode,
                        expCode
                );
                ingestionMapper.insertPosting(posting);
                long postingId = posting.getId();

                for (Long regionId : matchedRegionIds) {
                    ingestionMapper.insertPostingRegion(postingId, regionId);
                }
                ingestionMapper.insertPostingSource(sourceRecordId, postingId);

                if (pub.publishedDate() == null) {
                    ingestionMapper.insertQualityEvent(
                            sourceRecordId, postingId, "MISSING_PUBLISHED_DATE", "WARNING",
                            null, "招聘发布缺少有效发布日期", collectedAt
                    );
                }
                if (salary.min() == null && salary.max() == null) {
                    ingestionMapper.insertQualityEvent(
                            sourceRecordId, postingId, "MISSING_SALARY", "WARNING",
                            null, "招聘发布缺少有效月薪信息", collectedAt
                    );
                }
                processedCounter.incrementAndGet();
            }
        });

        ingestionMapper.updateBatchProgress(
                batchId, claimedStartedAt, totalCounter.get(), processedCounter.get(), failedCounter.get());
    }

    private BatchRuntimeContext buildRuntimeContext(long sourceId, long batchId) {
        Map<String, Long> cityMap = new HashMap<>();
        for (CatalogMapper.RegionRow r : catalogMapper.findAllRegions()) {
            if ("CITY".equals(r.regionLevel())) {
                cityMap.put(r.regionName(), r.id());
                if (r.regionName().endsWith("市") && r.regionName().length() > 1) {
                    cityMap.put(r.regionName().substring(0, r.regionName().length() - 1), r.id());
                }
            }
        }
        return new BatchRuntimeContext(sourceId, batchId, cityMap, new HashMap<>(), new HashMap<>());
    }

    private static List<Long> matchYrdRegionIds(String rawCity, Map<String, Long> cityMap) {
        List<String> candidates = RecruitmentFieldParser.extractCandidateCityNames(rawCity);
        List<Long> matched = new ArrayList<>();
        for (String c : candidates) {
            Long id = cityMap.get(c);
            if (id != null && !matched.contains(id)) {
                matched.add(id);
            }
        }
        return matched;
    }

    private Long resolveEnterpriseId(String enterpriseName, String originRef, Map<String, Long> cache) {
        if (enterpriseName == null || enterpriseName.isBlank()) {
            return null;
        }
        String key = truncate(enterpriseName.trim(), 255);
        Long cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        Long existing = ingestionMapper.findEnterpriseIdByName(key);
        if (existing != null) {
            cache.put(key, existing);
            return existing;
        }
        IngestionMapper.NewBatchEnterpriseRow row = new IngestionMapper.NewBatchEnterpriseRow(
                key, "采集来源记录: " + truncate(originRef, 200), "IT_SERVICE");
        ingestionMapper.insertBatchEnterprise(row);
        cache.put(key, row.getId());
        return row.getId();
    }

    private Long resolveStandardJobId(String jobName, Map<String, Long> cache) {
        String key = truncate(jobName.trim(), 255);
        Long cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        Long existing = ingestionMapper.findStandardJobIdByName(key);
        if (existing != null) {
            cache.put(key, existing);
            return existing;
        }
        IngestionMapper.NewBatchStandardJobRow row = new IngestionMapper.NewBatchStandardJobRow(key, "IT_ROLE");
        ingestionMapper.insertBatchStandardJob(row);
        cache.put(key, row.getId());
        return row.getId();
    }

    private static String firstNonBlank(Map<String, String> fields, String... keys) {
        for (String k : keys) {
            String v = fields.get(k);
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return null;
    }

    private static Integer parsePositiveInt(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            double d = Double.parseDouble(raw.trim());
            int v = (int) Math.round(d);
            return v > 0 ? v : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String truncate(String s, int maxLen) {
        if (s == null) {
            return null;
        }
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }

    private static String nullToDash(String s) {
        return (s == null || s.isBlank()) ? "-" : s;
    }

    private static String nullToEmpty(Integer n) {
        return n == null ? "" : String.valueOf(n);
    }

    private record BatchRuntimeContext(
            long sourceId,
            long batchId,
            Map<String, Long> cityNameToRegionId,
            Map<String, Long> enterpriseCache,
            Map<String, Long> standardJobCache
    ) {
    }
}
