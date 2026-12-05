package io.github.chipsking.talentforecast.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import io.github.chipsking.talentforecast.data.application.IngestionBatchWorker;
import io.github.chipsking.talentforecast.data.domain.TransientIngestionException;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.IngestionMapper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Implements: REQ-01, AC-01, D-05, D-08
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class IngestionBatchIntegrationTest extends AbstractDataMysqlTest {

    private static Path resolveRealZhaopinWorkbook() {
        List<Path> candidates = List.of(
                Path.of("..", "docs", "samples", "zhaopin-2024.xlsx"),
                Path.of("docs", "samples", "zhaopin-2024.xlsx")
        );
        return candidates.stream().filter(Files::exists).findFirst().orElse(candidates.get(0));
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private TestAuthSupport authSupport;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired(required = false)
    private IngestionBatchWorker batchWorker;

    @Autowired(required = false)
    private IngestionMapper ingestionMapper;

    @Value("${app.security.jwt-secret}")
    private String jwtSecret;

    @Test
    void ac01ShouldEnforceRedisIdempotencyOnBatchSubmission() throws Exception {
        String sourceId = createDataSource("src_idem_" + UUID.randomUUID().toString().substring(0, 6), "TEMPLATE", "sample.xlsx");
        String taskId = createTask(sourceId, "TEMPLATE_IMPORT");

        byte[] fileA = buildSampleZhaopinXlsx(List.<String[]>of(
                new String[]{"南京云软科技", "南京", "Java开发", "<p>熟悉Spring Boot</p>", "12000", "18000", "本科", "1-3年", "45456", "IT服务", "智联招聘"}
        ));
        byte[] fileB = buildSampleZhaopinXlsx(List.<String[]>of(
                new String[]{"杭州数智公司", "杭州", "算法工程师", "<p>熟悉PyTorch</p>", "18000", "28000", "硕士", "3-5年", "45457", "IT服务", "智联招聘"}
        ));

        String idemKey = UUID.randomUUID().toString();
        ResponseEntity<JsonNode> first = uploadBatchFile(taskId, "a.xlsx", fileA, idemKey);
        ResponseEntity<JsonNode> replay = uploadBatchFile(taskId, "a.xlsx", fileA, idemKey);
        ResponseEntity<JsonNode> conflict = uploadBatchFile(taskId, "b.xlsx", fileB, idemKey);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(replay.getBody().path("jobId").asText()).isEqualTo(first.getBody().path("jobId").asText());
        assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void ac01ShouldStreamExcelImportCleanHtmlFilterYangtzeDeltaAndDeduplicateRerun() throws Exception {
        assertThat(batchWorker).isNotNull();
        String srcKey = "src_stream_" + UUID.randomUUID().toString().substring(0, 6);
        String sourceId = createDataSource(srcKey, "TEMPLATE", "zhaopin-sample.xlsx");
        String taskId = createTask(sourceId, "TEMPLATE_IMPORT");

        byte[] xlsxBytes = buildSampleZhaopinXlsx(List.of(
                new String[]{"南京云算科技有限公司", "南京", "Java后端工程师", "<div><p>掌握Java&nbsp;编程<br/>熟悉MySQL</p></div>", "10000", "16000", "本科", "1-3年", "45456", "IT服务", "智联招聘", "JOB-001"},
                new String[]{"上海智联软件有限公司", "上海", "测试开发工程师", "<div>负责自动化测试与CI/CD</div>", "9000", "14000", "大专", "3-5年", "45460", "IT服务", "智联招聘", "JOB-002"},
                new String[]{"合肥科微信息科技有限公司", "合肥", "前端开发工程师", "负责Vue3开发", "", "", "本科", "应届生", "45480", "IT服务", "智联招聘", "JOB-003"},
                new String[]{"北京北方科技有限公司", "北京", "Java开发", "北京超范围记录", "15000", "25000", "本科", "3-5年", "45456", "IT服务", "智联招聘", "JOB-004"},
                new String[]{"南京某餐饮连锁有限公司", "南京", "店长", "非IT服务业记录", "6000", "8000", "大专", "1-3年", "45456", "餐饮服务", "智联招聘", "JOB-005"}
        ));

        ResponseEntity<JsonNode> accepted = uploadBatchFile(taskId, "sample.xlsx", xlsxBytes, UUID.randomUUID().toString());
        assertThat(accepted.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        long batchId = Long.parseLong(accepted.getBody().path("jobId").asText());

        batchWorker.executeBatch(batchId, accepted.getBody().path("requestId").asText());

        ResponseEntity<JsonNode> statusResp = restTemplate.exchange(
                "/api/v1/ingestion-batches/" + batchId, HttpMethod.GET, new HttpEntity<>(analystHeaders()), JsonNode.class);
        assertThat(statusResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(statusResp.getBody().path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(statusResp.getBody().path("progress").path("totalCount").asInt()).isEqualTo(5);
        assertThat(statusResp.getBody().path("progress").path("processedCount").asInt()).isEqualTo(5);

        // Verify 5 source_records, 3 YRD IT postings, HTML cleaned, and quality events recorded
        Integer sourceCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM source_record WHERE source_id = ?", Integer.class, Long.parseLong(sourceId));
        Integer postingCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT ps.posting_id) FROM posting_source ps " +
                        "JOIN source_record sr ON ps.source_record_id = sr.id WHERE sr.source_id = ?",
                Integer.class, Long.parseLong(sourceId));
        assertThat(sourceCount).isEqualTo(5);
        assertThat(postingCount).isEqualTo(3);

        List<String> descriptions = jdbcTemplate.queryForList(
                "SELECT rp.job_description FROM recruitment_posting rp " +
                        "JOIN posting_source ps ON rp.id = ps.posting_id " +
                        "JOIN source_record sr ON ps.source_record_id = sr.id WHERE sr.source_id = ?",
                String.class, Long.parseLong(sourceId)
        );
        assertThat(descriptions).noneMatch(d -> d.contains("<div>") || d.contains("<p>") || d.contains("<br"));

        Integer missingSalaryEvents = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM quality_event qe JOIN source_record sr ON qe.source_record_id = sr.id " +
                        "WHERE sr.source_id = ? AND qe.rule_code = 'MISSING_SALARY'",
                Integer.class, Long.parseLong(sourceId));
        Integer outRegionEvents = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM quality_event qe JOIN source_record sr ON qe.source_record_id = sr.id " +
                        "WHERE sr.source_id = ? AND qe.rule_code = 'OUT_OF_SCOPE_REGION'",
                Integer.class, Long.parseLong(sourceId));
        Integer outIndustryEvents = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM quality_event qe JOIN source_record sr ON qe.source_record_id = sr.id " +
                        "WHERE sr.source_id = ? AND qe.rule_code = 'OUT_OF_SCOPE_INDUSTRY'",
                Integer.class, Long.parseLong(sourceId));
        assertThat(missingSalaryEvents).isEqualTo(1);
        assertThat(outRegionEvents).isEqualTo(1);
        assertThat(outIndustryEvents).isEqualTo(1);

        // Re-run identical file with new Idempotency-Key -> zero duplicate inserts
        ResponseEntity<JsonNode> rerun = uploadBatchFile(taskId, "sample.xlsx", xlsxBytes, UUID.randomUUID().toString());
        assertThat(rerun.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        long rerunBatchId = Long.parseLong(rerun.getBody().path("jobId").asText());
        batchWorker.executeBatch(rerunBatchId, rerun.getBody().path("requestId").asText());

        Integer sourceCountAfterRerun = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM source_record WHERE source_id = ?", Integer.class, Long.parseLong(sourceId));
        Integer postingCountAfterRerun = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT ps.posting_id) FROM posting_source ps " +
                        "JOIN source_record sr ON ps.source_record_id = sr.id WHERE sr.source_id = ?",
                Integer.class, Long.parseLong(sourceId));
        assertThat(sourceCountAfterRerun).isEqualTo(5);
        assertThat(postingCountAfterRerun).isEqualTo(3);
    }

    @Test
    void ac01ShouldSupportManualEntryApiConnectorAndIncrementalCursorSemantics() throws Exception {
        assertThat(batchWorker).isNotNull();
        // 1. Manual entry without originRef -> 422
        String manualSrcId = createDataSource("src_manual_" + UUID.randomUUID().toString().substring(0, 6), "MANUAL", "manual-form");
        String manualTaskId = createTask(manualSrcId, "MANUAL_ENTRY");
        ResponseEntity<JsonNode> missingOrigin = submitJsonBatch(manualTaskId, Map.of(
                "mode", "MANUAL_ENTRY",
                "record", Map.of("enterpriseName", "南京软件企业", "originalJobName", "Java开发", "cityName", "南京")
        ), UUID.randomUUID().toString());
        assertThat(missingOrigin.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        // Valid manual entry
        ResponseEntity<JsonNode> manualOk = submitJsonBatch(manualTaskId, Map.of(
                "mode", "MANUAL_ENTRY",
                "record", Map.of(
                        "enterpriseName", "南京智软有限公司",
                        "originalJobName", "AI工程化工程师",
                        "jobDescription", "负责大模型服务部署",
                        "cityName", "南京",
                        "publishedDate", "2024-08-15",
                        "industryName", "IT服务",
                        "originRef", "manual-entry:20240815-01"
                )
        ), UUID.randomUUID().toString());
        assertThat(manualOk.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        batchWorker.executeBatch(Long.parseLong(manualOk.getBody().path("jobId").asText()), manualOk.getBody().path("requestId").asText());
        Integer manualCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM source_record WHERE source_id = ?", Integer.class, Long.parseLong(manualSrcId));
        assertThat(manualCount).isEqualTo(1);

        // 2. API Connector with transient failure -> QUEUED rollback + cursor untouched, then retry success -> cursor advances
        AtomicInteger callCounter = new AtomicInteger(0);
        HttpServer mockApi = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockApi.createContext("/jobs", exchange -> {
            int attempt = callCounter.incrementAndGet();
            if (attempt == 1) {
                byte[] err = "{\"error\":\"upstream overloaded\"}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(503, err.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(err);
                }
                return;
            }
            byte[] ok = """
                    {
                      "nextCursor": "cursor-2024-09",
                      "items": [
                        {
                          "sourceRecordKey": "API-001",
                          "enterpriseName": "苏州云智科技有限公司",
                          "originalJobName": "数据研发工程师",
                          "jobDescription": "负责数据仓库建设",
                          "cityName": "苏州",
                          "publishedDate": "2024-09-10",
                          "industryName": "IT服务",
                          "salaryMin": 12000,
                          "salaryMax": 20000
                        }
                      ]
                    }
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, ok.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(ok);
            }
        });
        mockApi.start();

        try {
            String apiSrcId = createDataSource("src_api_" + UUID.randomUUID().toString().substring(0, 6), "API", "http://127.0.0.1:" + mockApi.getAddress().getPort() + "/jobs");
            String apiTaskId = createTask(apiSrcId, "INCREMENTAL");
            ResponseEntity<JsonNode> apiBatchResp = submitJsonBatch(apiTaskId, Map.of(
                    "mode", "API_CONNECTOR",
                    "endpointUrl", "http://127.0.0.1:" + mockApi.getAddress().getPort() + "/jobs"
            ), UUID.randomUUID().toString());
            assertThat(apiBatchResp.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
            long apiBatchId = Long.parseLong(apiBatchResp.getBody().path("jobId").asText());
            String reqId = apiBatchResp.getBody().path("requestId").asText();

            // Attempt 1 throws TransientIngestionException and reverts batch back to QUEUED without advancing cursor
            assertThatThrownBy(() -> batchWorker.executeBatch(apiBatchId, reqId))
                    .isInstanceOf(TransientIngestionException.class);

            String stateAfterFail = jdbcTemplate.queryForObject(
                    "SELECT state_code FROM ingestion_batch WHERE id = ?", String.class, apiBatchId);
            String cursorAfterFail = jdbcTemplate.queryForObject(
                    "SELECT incremental_cursor FROM ingestion_task WHERE id = ?", String.class, Long.parseLong(apiTaskId));
            assertThat(stateAfterFail).isEqualTo("QUEUED");
            assertThat(cursorAfterFail).isNull();

            // Attempt 2 succeeds and advances incremental_cursor
            batchWorker.executeBatch(apiBatchId, reqId);
            String stateAfterRetry = jdbcTemplate.queryForObject(
                    "SELECT state_code FROM ingestion_batch WHERE id = ?", String.class, apiBatchId);
            String cursorAfterRetry = jdbcTemplate.queryForObject(
                    "SELECT incremental_cursor FROM ingestion_task WHERE id = ?", String.class, Long.parseLong(apiTaskId));
            assertThat(stateAfterRetry).isEqualTo("SUCCEEDED");
            assertThat(cursorAfterRetry).isEqualTo("cursor-2024-09");
        } finally {
            mockApi.stop(0);
        }
    }

    @Test
    void ac01ShouldReclaimStaleRunningBatchAndPreventStaleTerminalOverwrite() {
        assertThat(ingestionMapper).isNotNull();
        String srcId = createDataSource("src_claim_" + UUID.randomUUID().toString().substring(0, 6), "TEMPLATE", "claim.xlsx");
        String taskId = createTask(srcId, "TEMPLATE_IMPORT");

        jdbcTemplate.update(
                "INSERT INTO ingestion_batch (task_id, input_ref, state_code, accepted_at, started_at, request_id) " +
                        "VALUES (?, 'local://missing.xlsx', 'RUNNING', NOW(6), NOW(6) - INTERVAL 20 MINUTE, 'req-stale')",
                Long.parseLong(taskId)
        );
        Long batchId = jdbcTemplate.queryForObject(
                "SELECT id FROM ingestion_batch WHERE task_id = ? ORDER BY id DESC LIMIT 1", Long.class, Long.parseLong(taskId));

        LocalDateTime oldStartedAt = jdbcTemplate.queryForObject(
                "SELECT started_at FROM ingestion_batch WHERE id = ?", LocalDateTime.class, batchId);
        LocalDateTime newClaimedAt = LocalDateTime.now(ZoneOffset.ofHours(8)).withNano(0);
        int reclaimed = ingestionMapper.claimBatchForExecution(batchId, newClaimedAt);
        assertThat(reclaimed).isEqualTo(1);

        int staleUpdate = ingestionMapper.completeBatchFailed(
                batchId, oldStartedAt, "STALE", "should not overwrite", LocalDateTime.now(ZoneOffset.ofHours(8)), 0, 0, 0);
        assertThat(staleUpdate).isZero();

        int validUpdate = ingestionMapper.completeBatchSucceeded(
                batchId, newClaimedAt, LocalDateTime.now(ZoneOffset.ofHours(8)), 0, 0, 0);
        assertThat(validUpdate).isEqualTo(1);
    }

    @Test
    void ac01ShouldStreamRealZhaopin2024WorkbookWhenPresentOnHost() throws Exception {
        Path realZhaopinPath = resolveRealZhaopinWorkbook();
        Assumptions.assumeTrue(Files.exists(realZhaopinPath), "Real Zhaopin 2024 workbook not present on host");
        assertThat(batchWorker).isNotNull();

        String srcIdStr = createDataSource("src_zhaopin_real_" + UUID.randomUUID().toString().substring(0, 6),
                "TEMPLATE", "docs/samples/zhaopin-2024.xlsx");
        String taskIdStr = createTask(srcIdStr, "TEMPLATE_IMPORT");
        byte[] realBytes = Files.readAllBytes(realZhaopinPath);

        ResponseEntity<JsonNode> accepted = uploadBatchFile(taskIdStr, "zhaopin-2024.xlsx", realBytes, UUID.randomUUID().toString());
        assertThat(accepted.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        long batchId = Long.parseLong(accepted.getBody().path("jobId").asText());
        batchWorker.executeBatch(batchId, accepted.getBody().path("requestId").asText());

        long sourceId = Long.parseLong(srcIdStr);
        Integer totalImportedSources = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM source_record WHERE source_id = ?", Integer.class, sourceId);
        Integer yrdPostings = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT ps.posting_id) FROM posting_source ps " +
                        "JOIN source_record sr ON ps.source_record_id = sr.id WHERE sr.source_id = ?",
                Integer.class, sourceId);
        Integer outOfScopeEvents = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM quality_event qe JOIN source_record sr ON qe.source_record_id = sr.id " +
                        "WHERE sr.source_id = ? AND qe.rule_code = 'OUT_OF_SCOPE_REGION'",
                Integer.class, sourceId);
        Integer htmlRemaining = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM recruitment_posting rp " +
                        "JOIN posting_source ps ON rp.id = ps.posting_id " +
                        "JOIN source_record sr ON ps.source_record_id = sr.id " +
                        "WHERE sr.source_id = ? AND (rp.job_description LIKE '%<div%' OR rp.job_description LIKE '%<p>%' OR rp.job_description LIKE '%<br%')",
                Integer.class, sourceId);
        Map<String, Object> dateBounds = jdbcTemplate.queryForMap(
                "SELECT MIN(rp.published_date) AS minDate, MAX(rp.published_date) AS maxDate " +
                        "FROM recruitment_posting rp JOIN posting_source ps ON rp.id = ps.posting_id " +
                        "JOIN source_record sr ON ps.source_record_id = sr.id WHERE sr.source_id = ?",
                sourceId
        );

        assertThat(totalImportedSources).isEqualTo(13464);
        assertThat(yrdPostings).isEqualTo(2800);
        assertThat(outOfScopeEvents).isEqualTo(10664);
        assertThat(htmlRemaining).isZero();
        assertThat(String.valueOf(dateBounds.get("minDate"))).isEqualTo("2024-05-09");
        assertThat(String.valueOf(dateBounds.get("maxDate"))).isEqualTo("2024-09-28");
    }

    private String createDataSource(String key, String channel, String originRef) {
        HttpHeaders headers = analystHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<JsonNode> resp = restTemplate.exchange(
                "/api/v1/data-sources",
                HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "sourceKey", key,
                        "sourceName", "Test Source " + key,
                        "channel", channel,
                        "originRef", originRef,
                        "complianceBasis", "Authorized Test Basis"
                ), headers),
                JsonNode.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return resp.getBody().path("sourceId").asText();
    }

    private String createTask(String sourceId, String methodCode) {
        HttpHeaders headers = analystHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<JsonNode> resp = restTemplate.exchange(
                "/api/v1/ingestion-tasks",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("sourceId", sourceId, "methodCode", methodCode, "stateCode", "ACTIVE"), headers),
                JsonNode.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return resp.getBody().path("taskId").asText();
    }

    private ResponseEntity<JsonNode> uploadBatchFile(String taskId, String filename, byte[] bytes, String idempotencyKey) {
        HttpHeaders headers = analystHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return filename;
            }
        });
        return restTemplate.exchange(
                "/api/v1/ingestion-tasks/" + taskId + "/batches",
                HttpMethod.POST,
                new HttpEntity<>(body, headers),
                JsonNode.class
        );
    }

    private ResponseEntity<JsonNode> submitJsonBatch(String taskId, Map<String, Object> payload, String idempotencyKey) {
        HttpHeaders headers = analystHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        return restTemplate.exchange(
                "/api/v1/ingestion-tasks/" + taskId + "/batches",
                HttpMethod.POST,
                new HttpEntity<>(payload, headers),
                JsonNode.class
        );
    }

    private HttpHeaders analystHeaders() {
        return authSupport.bearerHeaders(
                jwtSecret,
                910L,
                List.of("DATA_ANALYST"),
                List.of("data_source:read", "data_source:write", "ingestion:read", "ingestion:write", "posting:read")
        );
    }

    private static byte[] buildSampleZhaopinXlsx(List<String[]> rows) throws Exception {
        String[] headers = {"企业名称", "工作城市", "招聘岗位", "职位描述", "最低月薪", "最高月薪", "学历要求", "要求经验", "招聘发布日期", "初级分类", "来源", "原生ID"};
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("智联招聘数据库2024");
            Row hdrRow = sheet.createRow(0);
            for (int c = 0; c < headers.length; c++) {
                hdrRow.createCell(c).setCellValue(headers[c]);
            }
            for (int r = 0; r < rows.size(); r++) {
                Row dataRow = sheet.createRow(r + 1);
                String[] vals = rows.get(r);
                for (int c = 0; c < vals.length; c++) {
                    dataRow.createCell(c).setCellValue(vals[c]);
                }
            }
            wb.write(bos);
            return bos.toByteArray();
        }
    }
}
