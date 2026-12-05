package io.github.chipsking.talentforecast.data.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.data.domain.ApiException;
import io.github.chipsking.talentforecast.data.domain.DataAuthPrincipal;
import io.github.chipsking.talentforecast.data.infrastructure.http.UserConfigClient;
import io.github.chipsking.talentforecast.data.infrastructure.mq.CrossServiceAuditPublisher;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.QualityGovernanceMapper;
import io.github.chipsking.talentforecast.data.interfaces.web.PageView;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

// Implements: REQ-02, AC-02
@Service
public class QualityGovernanceService {

    private static final ZoneOffset CHINA_OFFSET = ZoneOffset.ofHours(8);
    private static final String DEFAULT_DEDUCTION_RULES =
            "{\"base\":100,\"missing_required\":20,\"missing_salary\":10,\"duplicate_record\":30,\"format_anomaly\":15,\"min\":0}";
    private static final Set<String> VALID_DECISIONS = Set.of("MERGE", "KEEP_SEPARATE");
    private static final Pattern HTML_LEFTOVER = Pattern.compile("(?is)<\\s*/?\\s*(?:br|p|div|span|li)\\b[^>]*>");

    private final QualityGovernanceMapper mapper;
    private final UserConfigClient userConfigClient;
    private final CrossServiceAuditPublisher auditPublisher;
    private final TransactionTemplate txTemplate;
    private final ObjectMapper objectMapper;
    private final StringRedisTemplate redisTemplate;

    public QualityGovernanceService(QualityGovernanceMapper mapper,
                                    UserConfigClient userConfigClient,
                                    CrossServiceAuditPublisher auditPublisher,
                                    TransactionTemplate txTemplate,
                                    ObjectMapper objectMapper,
                                    StringRedisTemplate redisTemplate) {
        this.mapper = mapper;
        this.userConfigClient = userConfigClient;
        this.auditPublisher = auditPublisher;
        this.txTemplate = txTemplate;
        this.objectMapper = objectMapper;
        this.redisTemplate = redisTemplate;
    }

    public PageView<QualityEventView> queryQualityEvents(Long postingId,
                                                         Long sourceRecordId,
                                                         String ruleCode,
                                                         String eventType,
                                                         String cursor,
                                                         int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        Long cursorId = parseOptionalLong(cursor, "cursor");
        List<QualityGovernanceMapper.QualityEventRow> rows = mapper.queryQualityEvents(
                postingId, sourceRecordId, trimToNull(ruleCode), trimToNull(eventType), cursorId, safeLimit + 1);
        boolean hasMore = rows.size() > safeLimit;
        List<QualityGovernanceMapper.QualityEventRow> pageRows = hasMore ? rows.subList(0, safeLimit) : rows;
        long total = mapper.countQualityEvents(postingId, sourceRecordId, trimToNull(ruleCode), trimToNull(eventType));
        String nextCursor = hasMore ? String.valueOf(pageRows.get(pageRows.size() - 1).id()) : null;
        return new PageView<>(pageRows.stream().map(QualityGovernanceService::toEventView).toList(), nextCursor, total);
    }

    public QualityEventView recordOrEvaluateEvent(DataAuthPrincipal actor,
                                                  String sourceRecordIdStr,
                                                  String postingIdStr,
                                                  String precedingEventIdStr,
                                                  String ruleCode,
                                                  String eventType,
                                                  String basis) {
        if (isBlank(eventType)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_EVENT_TYPE", "事件类型 eventType 不能为空");
        }
        String normalizedType = eventType.trim().toUpperCase();
        Long postingId = parseOptionalLong(postingIdStr, "postingId");
        Long sourceRecordId = parseOptionalLong(sourceRecordIdStr, "sourceRecordId");
        if (sourceRecordId == null && postingId != null) {
            sourceRecordId = mapper.findFirstSourceRecordIdByPosting(postingId);
        }
        if (sourceRecordId == null) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "MISSING_SOURCE_RECORD", "缺少可关联的来源记录 sourceRecordId");
        }
        QualityGovernanceMapper.SourceRecordRow sourceRecord = mapper.findSourceRecordById(sourceRecordId);
        if (sourceRecord == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "SOURCE_RECORD_NOT_FOUND", "来源记录不存在: " + sourceRecordId);
        }
        QualityGovernanceMapper.PostingRow posting = postingId == null ? null : mapper.findPostingById(postingId);
        if (postingId != null && posting == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "POSTING_NOT_FOUND", "招聘发布不存在: " + postingId);
        }

        Long precedingEventId = parseOptionalLong(precedingEventIdStr, "precedingEventId");
        if (precedingEventId != null) {
            QualityGovernanceMapper.QualityEventRow prev = mapper.findQualityEventById(precedingEventId);
            if (prev == null) {
                throw new ApiException(HttpStatus.NOT_FOUND, "PRECEDING_EVENT_NOT_FOUND", "前置质量事件不存在: " + precedingEventId);
            }
            if (prev.sourceRecordId() != sourceRecordId) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PRECEDING_EVENT_MISMATCH", "前置质量事件与当前来源记录不匹配");
            }
        }

        LocalDateTime now = LocalDateTime.now(CHINA_OFFSET);
        Long actorId = actor == null ? null : actor.userId();
        if ("QUALITY_CHECK".equals(normalizedType) || "SCORED".equals(normalizedType)) {
            EvaluationOutcome outcome = evaluateQuality(sourceRecord, posting);
            String resolvedRule = isBlank(ruleCode) ? "SCORE_EVALUATION" : ruleCode.trim().toUpperCase();
            String finalEventType = outcome.score() == null ? "UNSCORED_NO_BASIS" : "SCORED";
            QualityGovernanceMapper.NewQualityEventRow newRow = new QualityGovernanceMapper.NewQualityEventRow(
                    sourceRecordId, postingId, precedingEventId, resolvedRule, finalEventType,
                    outcome.score(), outcome.basis(), actorId, now
            );
            mapper.insertQualityEvent(newRow);
            return toEventView(mapper.findQualityEventById(newRow.getId()));
        }

        if (isBlank(ruleCode) || isBlank(basis)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_QUALITY_EVENT", "人工质量处理事件必须填写 ruleCode 与 basis");
        }
        QualityGovernanceMapper.NewQualityEventRow newRow = new QualityGovernanceMapper.NewQualityEventRow(
                sourceRecordId, postingId, precedingEventId, ruleCode.trim().toUpperCase(),
                normalizedType, null, basis.trim(), actorId, now
        );
        mapper.insertQualityEvent(newRow);
        return toEventView(mapper.findQualityEventById(newRow.getId()));
    }

    public PostingMergeReviewView submitMergeReview(DataAuthPrincipal actor,
                                                    String candidateIdStr,
                                                    String targetIdStr,
                                                    String decisionCode,
                                                    Map<String, Object> evidence) {
        long candidateId = parseRequiredLong(candidateIdStr, "candidatePostingId");
        long targetId = parseRequiredLong(targetIdStr, "targetPostingId");
        if (candidateId == targetId) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "SAME_POSTING_MERGE", "候选发布与目标发布不能为同一记录");
        }
        if (isBlank(decisionCode) || !VALID_DECISIONS.contains(decisionCode.trim().toUpperCase())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MERGE_DECISION", "decisionCode 必须为 MERGE 或 KEEP_SEPARATE");
        }
        String normalizedDecision = decisionCode.trim().toUpperCase();
        String evidenceJson = serializeEvidence(evidence);
        LocalDateTime now = LocalDateTime.now(CHINA_OFFSET);

        PostingMergeReviewView view = txTemplate.execute(status -> {
            QualityGovernanceMapper.PostingRow candidate = mapper.findPostingForUpdate(candidateId);
            if (candidate == null) {
                throw new ApiException(HttpStatus.NOT_FOUND, "CANDIDATE_POSTING_NOT_FOUND", "候选发布不存在: " + candidateId);
            }
            QualityGovernanceMapper.PostingRow target = mapper.findPostingForUpdate(targetId);
            if (target == null) {
                throw new ApiException(HttpStatus.NOT_FOUND, "TARGET_POSTING_NOT_FOUND", "目标发布不存在: " + targetId);
            }

            if ("MERGE".equals(normalizedDecision)) {
                if (!"ACTIVE".equals(target.recordState()) || target.mergedIntoId() != null) {
                    throw new ApiException(HttpStatus.CONFLICT, "MERGE_TARGET_CONFLICT", "目标发布已非 ACTIVE 状态，请刷新后重试");
                }
                int updated = mapper.mergeCandidatePosting(candidateId, targetId);
                if (updated != 1) {
                    throw new ApiException(HttpStatus.CONFLICT, "MERGE_CONFLICT", "候选发布已被其他操作并发变更或归并，请刷新后重试");
                }
            }

            QualityGovernanceMapper.NewMergeReviewRow row = new QualityGovernanceMapper.NewMergeReviewRow(
                    candidateId, targetId, actor.userId(), normalizedDecision, evidenceJson, now
            );
            mapper.insertMergeReview(row);
            return new PostingMergeReviewView(
                    String.valueOf(row.getId()),
                    String.valueOf(candidateId),
                    String.valueOf(targetId),
                    String.valueOf(actor.userId()),
                    normalizedDecision,
                    evidence == null ? Map.of() : evidence,
                    OffsetDateTime.of(now, CHINA_OFFSET)
            );
        });

        auditPublisher.publish(
                actor.userId(),
                "POSTING_MERGE_REVIEW",
                "posting:" + candidateId + "->posting:" + targetId,
                "SUCCESS",
                "decision=" + normalizedDecision + ",reviewId=" + view.reviewId(),
                true
        );
        if ("MERGE".equals(normalizedDecision)) {
            try {
                redisTemplate.opsForValue().increment(SkillExtractionService.DASHBOARD_CACHE_VERSION_KEY);
            } catch (Exception ignored) {
            }
        }
        return view;
    }

    public PostingEvidenceView getPostingSources(long postingId) {
        QualityGovernanceMapper.PostingRow posting = mapper.findPostingById(postingId);
        if (posting == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "POSTING_NOT_FOUND", "招聘发布不存在: " + postingId);
        }
        List<Long> mergedChildIds = mapper.findMergedChildPostingIds(postingId);
        List<QualityGovernanceMapper.ProvenanceSourceRow> rows = mapper.findProvenanceSources(postingId);
        List<SourceEvidenceItem> items = rows.stream()
                .map(r -> new SourceEvidenceItem(
                        String.valueOf(r.sourceRecordId()),
                        String.valueOf(r.attachedPostingId()),
                        String.valueOf(r.sourceId()),
                        r.sourceKey(),
                        r.sourceName(),
                        r.channel(),
                        r.complianceBasis(),
                        String.valueOf(r.batchId()),
                        r.originRef(),
                        OffsetDateTime.of(r.collectedAt(), CHINA_OFFSET)
                ))
                .toList();
        return new PostingEvidenceView(
                String.valueOf(posting.id()),
                posting.originalJobName(),
                posting.recordState(),
                posting.mergedIntoId() == null ? null : String.valueOf(posting.mergedIntoId()),
                mergedChildIds.stream().map(String::valueOf).toList(),
                items
        );
    }

    private EvaluationOutcome evaluateQuality(QualityGovernanceMapper.SourceRecordRow sr,
                                              QualityGovernanceMapper.PostingRow posting) {
        boolean hasOrigin = sr.originRef() != null && !sr.originRef().isBlank();
        boolean hasRawFields = hasNonEmptyJsonFields(sr.rawFields());
        if (!hasOrigin || !hasRawFields) {
            return new EvaluationOutcome(null, "缺少质量评分依据：来源记录缺少 origin_ref 或有效原始字段（raw_fields），质量分按规范留空（score=NULL）");
        }

        Optional<String> liveRuleOpt = userConfigClient.fetchConfigValue("quality.score.deduction_rules");
        String ruleJson = liveRuleOpt.orElse(DEFAULT_DEDUCTION_RULES);
        String ruleSource = liveRuleOpt.isPresent() ? "user-service:system_config" : "default_baseline";

        DeductionRules rules;
        try {
            JsonNode root = objectMapper.readTree(ruleJson);
            rules = new DeductionRules(
                    root.path("base").asInt(100),
                    root.path("missing_required").asInt(20),
                    root.path("missing_salary").asInt(10),
                    root.path("duplicate_record").asInt(30),
                    root.path("format_anomaly").asInt(15),
                    root.path("min").asInt(0)
            );
        } catch (Exception ex) {
            return new EvaluationOutcome(null, "缺少质量评分依据：质量扣分规则配置解析失败，质量分留空（score=NULL）");
        }

        if (posting == null) {
            return new EvaluationOutcome(null, "缺少质量评分依据：未关联已入库招聘发布记录，质量分留空（score=NULL）");
        }

        List<String> triggeredRules = new ArrayList<>();
        int deduction = 0;

        if (isBlank(posting.originalJobName()) || posting.publishedDate() == null || posting.enterpriseId() == null) {
            triggeredRules.add("MISSING_REQUIRED(-" + rules.missingRequired() + ")");
            deduction += rules.missingRequired();
        }
        if (posting.salaryMin() == null && posting.salaryMax() == null) {
            triggeredRules.add("MISSING_SALARY(-" + rules.missingSalary() + ")");
            deduction += rules.missingSalary();
        }
        if (posting.enterpriseId() != null && !isBlank(posting.originalJobName()) && posting.publishedDate() != null) {
            int dupCount = mapper.countActiveDuplicates(
                    posting.id(), posting.enterpriseId(), posting.originalJobName(), posting.publishedDate());
            if (dupCount > 0) {
                triggeredRules.add("DUPLICATE_RECORD(-" + rules.duplicateRecord() + ",peers=" + dupCount + ")");
                deduction += rules.duplicateRecord();
            }
        }
        boolean salaryRangeAnomaly = posting.salaryMin() != null && posting.salaryMax() != null
                && posting.salaryMin() > posting.salaryMax();
        boolean htmlLeftover = posting.jobDescription() != null && HTML_LEFTOVER.matcher(posting.jobDescription()).find();
        if (salaryRangeAnomaly || htmlLeftover) {
            triggeredRules.add("FORMAT_ANOMALY(-" + rules.formatAnomaly() + ")");
            deduction += rules.formatAnomaly();
        }

        int finalScore = Math.max(rules.min(), rules.base() - deduction);
        String basisText = "ruleSource=" + ruleSource + ";base=" + rules.base()
                + ";deduction=" + deduction + ";triggered="
                + (triggeredRules.isEmpty() ? "NONE" : String.join(",", triggeredRules));
        return new EvaluationOutcome(BigDecimal.valueOf(finalScore), basisText);
    }

    private boolean hasNonEmptyJsonFields(String rawFields) {
        if (isBlank(rawFields)) {
            return false;
        }
        try {
            JsonNode node = objectMapper.readTree(rawFields);
            return node.isObject() && node.size() > 0;
        } catch (Exception ex) {
            return false;
        }
    }

    private String serializeEvidence(Map<String, Object> evidence) {
        try {
            return objectMapper.writeValueAsString(evidence == null ? Map.of() : evidence);
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_EVIDENCE", "归并依据格式无效", ex);
        }
    }

    private static QualityEventView toEventView(QualityGovernanceMapper.QualityEventRow r) {
        return new QualityEventView(
                String.valueOf(r.id()),
                String.valueOf(r.sourceRecordId()),
                r.postingId() == null ? null : String.valueOf(r.postingId()),
                r.precedingEventId() == null ? null : String.valueOf(r.precedingEventId()),
                r.ruleCode(),
                r.eventType(),
                r.score(),
                r.basis(),
                r.actorId() == null ? null : String.valueOf(r.actorId()),
                OffsetDateTime.of(r.occurredAt(), CHINA_OFFSET)
        );
    }

    private static long parseRequiredLong(String raw, String field) {
        if (isBlank(raw)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", field + " 不能为空");
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", field + " 格式无效");
        }
    }

    private static Long parseOptionalLong(String raw, String field) {
        return isBlank(raw) ? null : parseRequiredLong(raw, field);
    }

    private static String trimToNull(String s) {
        return isBlank(s) ? null : s.trim();
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private record EvaluationOutcome(BigDecimal score, String basis) {}

    private record DeductionRules(int base, int missingRequired, int missingSalary, int duplicateRecord,
                                  int formatAnomaly, int min) {}

    public record QualityEventView(
            String eventId,
            String sourceRecordId,
            String postingId,
            String precedingEventId,
            String ruleCode,
            String eventType,
            BigDecimal score,
            String basis,
            String actorId,
            OffsetDateTime occurredAt
    ) {}

    public record PostingMergeReviewView(
            String reviewId,
            String candidatePostingId,
            String targetPostingId,
            String reviewerId,
            String decisionCode,
            Map<String, Object> evidence,
            OffsetDateTime reviewedAt
    ) {}

    public record SourceEvidenceItem(
            String sourceRecordId,
            String attachedPostingId,
            String sourceId,
            String sourceKey,
            String sourceName,
            String channel,
            String complianceBasis,
            String batchId,
            String originRef,
            OffsetDateTime collectedAt
    ) {}

    public record PostingEvidenceView(
            String postingId,
            String originalJobName,
            String recordState,
            String mergedIntoId,
            List<String> mergedFromPostingIds,
            List<SourceEvidenceItem> sources
    ) {}
}
