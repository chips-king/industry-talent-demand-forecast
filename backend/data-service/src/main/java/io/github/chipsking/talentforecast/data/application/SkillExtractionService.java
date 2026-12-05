package io.github.chipsking.talentforecast.data.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.data.domain.ApiException;
import io.github.chipsking.talentforecast.data.domain.DataAuthPrincipal;
import io.github.chipsking.talentforecast.data.infrastructure.http.AiServiceClient;
import io.github.chipsking.talentforecast.data.infrastructure.mq.CrossServiceAuditPublisher;
import io.github.chipsking.talentforecast.data.infrastructure.mq.SkillExtractionDispatcher;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.QualityGovernanceMapper;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.SkillMapper;
import io.github.chipsking.talentforecast.data.infrastructure.redis.RedisIdempotencyService;
import io.github.chipsking.talentforecast.data.interfaces.web.JobView;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

// Implements: REQ-04, AC-04, D-05, D-08
@Service
public class SkillExtractionService {

    public static final String DASHBOARD_CACHE_VERSION_KEY = "dashboard:cache:version";
    private static final ZoneOffset CHINA_OFFSET = ZoneOffset.ofHours(8);
    private static final Pattern MULTI_WS = Pattern.compile("\\s+");
    private static final Set<String> PROTECTED_MANUAL_STATES = Set.of("MANUAL_CONFIRMED", "MANUAL_REJECTED");

    private final SkillMapper skillMapper;
    private final QualityGovernanceMapper governanceMapper;
    private final AiServiceClient aiServiceClient;
    private final CrossServiceAuditPublisher auditPublisher;
    private final RedisIdempotencyService idempotencyService;
    private final SkillExtractionDispatcher dispatcher;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public SkillExtractionService(SkillMapper skillMapper,
                                  QualityGovernanceMapper governanceMapper,
                                  AiServiceClient aiServiceClient,
                                  CrossServiceAuditPublisher auditPublisher,
                                  RedisIdempotencyService idempotencyService,
                                  SkillExtractionDispatcher dispatcher,
                                  StringRedisTemplate redisTemplate,
                                  ObjectMapper objectMapper) {
        this.skillMapper = skillMapper;
        this.governanceMapper = governanceMapper;
        this.aiServiceClient = aiServiceClient;
        this.auditPublisher = auditPublisher;
        this.idempotencyService = idempotencyService;
        this.dispatcher = dispatcher;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    public List<SkillTagView> listSkillTags(String kindCode, String stateCode) {
        String normalizedKind = isBlank(kindCode) ? null : normalizeKindCode(kindCode);
        String normalizedState = isBlank(stateCode) ? null : stateCode.trim().toUpperCase(Locale.ROOT);
        return skillMapper.listSkillTags(normalizedKind, normalizedState).stream()
                .map(SkillExtractionService::toTagView)
                .toList();
    }

    public SkillTagView createSkillTag(String skillCode, String skillName, String kindCode) {
        if (isBlank(skillCode) || isBlank(skillName) || isBlank(kindCode)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SKILL_TAG", "技能编码、名称与类别不能为空");
        }
        String normKind = normalizeKindCode(kindCode);
        SkillMapper.NewSkillTagRow row = new SkillMapper.NewSkillTagRow(
                skillCode.trim().getBytes(StandardCharsets.UTF_8),
                skillName.trim(),
                normKind,
                "ACTIVE"
        );
        try {
            skillMapper.insertSkillTag(row);
        } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "SKILL_CODE_EXISTS", "技能标签编码已存在: " + skillCode, ex);
        }
        return toTagView(skillMapper.findSkillTagById(row.getId()));
    }

    public SkillTagView updateSkillTag(long skillId, String skillName, String kindCode, String stateCode) {
        SkillMapper.SkillTagRow existing = skillMapper.findSkillTagById(skillId);
        if (existing == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "SKILL_TAG_NOT_FOUND", "技能标签不存在: " + skillId);
        }
        String finalName = isBlank(skillName) ? existing.skillName() : skillName.trim();
        String finalKind = isBlank(kindCode) ? existing.kindCode() : normalizeKindCode(kindCode);
        String finalState = isBlank(stateCode) ? existing.stateCode() : stateCode.trim().toUpperCase(Locale.ROOT);
        if (!"ACTIVE".equals(finalState) && !"DISABLED".equals(finalState)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATE_CODE", "不支持的标签状态: " + finalState);
        }
        skillMapper.updateSkillTag(skillId, finalName, finalKind, finalState);
        return toTagView(skillMapper.findSkillTagById(skillId));
    }

    public PostingSkillsView extractForPosting(DataAuthPrincipal actor,
                                               long postingId,
                                               String modelConfigVersionIdStr,
                                               String mappingModelConfigVersionIdStr,
                                               Boolean useModelOpt) {
        SkillMapper.PostingTextRow posting = requireActivePosting(postingId);
        if (isBlank(posting.jobDescription())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INSUFFICIENT_POSTING_TEXT",
                    "职位描述缺失或为空，无法执行技能抽取");
        }

        Long sourceRecordId = governanceMapper.findFirstSourceRecordIdByPosting(postingId);
        List<SkillMapper.SkillTagRow> activeTags = skillMapper.listSkillTags(null, "ACTIVE");
        boolean useModel = (useModelOpt == null || useModelOpt) && !isBlank(modelConfigVersionIdStr);
        Long actorId = actor == null ? null : actor.userId();

        if (!useModel) {
            int matchedCount = matchDictionaryOnly(postingId, posting.jobDescription(), sourceRecordId, activeTags);
            auditPublisher.publish(actorId, "SKILL_EXTRACTION_DICT", "posting:" + postingId, "SUCCESS",
                    "mode=DICTIONARY_ONLY, matchedCount=" + matchedCount, false);
            bumpDashboardCacheVersion();
            return new PostingSkillsView(String.valueOf(postingId), loadPostingSkillViews(postingId), matchedCount, List.of());
        }

        long modelCfgId = parseRequiredLong(modelConfigVersionIdStr, "modelConfigVersionId");
        String mappingCfgId = isBlank(mappingModelConfigVersionIdStr) ? modelConfigVersionIdStr : mappingModelConfigVersionIdStr;

        List<AiServiceClient.ExtractedSkillItem> extracted = aiServiceClient.extractSkills(
                String.valueOf(modelCfgId),
                String.valueOf(postingId),
                posting.originalJobName(),
                posting.jobDescription()
        );

        if (extracted.isEmpty()) {
            auditPublisher.publishStrict(actorId, "SKILL_EXTRACTION_EMPTY", "posting:" + postingId, "SUCCESS",
                    "modelConfigVersionId=" + modelCfgId + ", extractedCount=0");
            return new PostingSkillsView(String.valueOf(postingId), loadPostingSkillViews(postingId), 0, List.of());
        }

        // Re-check active posting state after external LLM call before persisting
        SkillMapper.PostingTextRow latestPosting = skillMapper.findPostingTextById(postingId);
        if (latestPosting == null || !"ACTIVE".equals(latestPosting.recordState())) {
            throw new ApiException(HttpStatus.CONFLICT, "POSTING_STATE_CHANGED", "岗位状态已变更，本次抽取结果取消写入");
        }

        List<MappingSuggestion> suggestions = new ArrayList<>();
        for (AiServiceClient.ExtractedSkillItem item : extracted) {
            String targetKind = normalizeKindCode(item.category());
            List<SkillMapper.SkillTagRow> sameCategoryTags = activeTags.stream()
                    .filter(t -> targetKind.equals(t.kindCode()))
                    .toList();
            String normRaw = normalizeTerm(item.skillName());
            List<SkillMapper.SkillTagRow> exactMatches = sameCategoryTags.stream()
                    .filter(t -> normalizeTerm(t.skillName()).equals(normRaw))
                    .toList();

            if (exactMatches.size() == 1) {
                SkillMapper.SkillTagRow matched = exactMatches.get(0);
                upsertAutoLinkRespectingManual(postingId, matched.id(), sourceRecordId, modelCfgId, item.evidence());
            } else {
                List<SkillMapper.SkillTagRow> candidates = findCandidates(normRaw, exactMatches, sameCategoryTags);
                if (candidates.isEmpty()) {
                    suggestions.add(new MappingSuggestion(
                            item.skillName(), item.category(), item.evidence(), null,
                            "词典中无匹配候选标签，需人工选择或新增标准标签"));
                } else {
                    suggestions.add(resolveViaT02(mappingCfgId, item, candidates));
                }
            }
        }

        auditPublisher.publish(actorId, "SKILL_EXTRACTION_MODEL", "posting:" + postingId, "SUCCESS",
                "modelConfigVersionId=" + modelCfgId + ", extracted=" + extracted.size()
                        + ", suggestions=" + suggestions.size(), false);
        bumpDashboardCacheVersion();
        return new PostingSkillsView(String.valueOf(postingId), loadPostingSkillViews(postingId), extracted.size(), suggestions);
    }

    public PostingSkillsView correctPostingSkill(DataAuthPrincipal actor,
                                                 long postingId,
                                                 long skillId,
                                                 String desiredStateRaw,
                                                 String evidence,
                                                 String expectedCurrentState) {
        SkillMapper.PostingTextRow posting = requireActivePosting(postingId);
        SkillMapper.SkillTagRow tag = skillMapper.findSkillTagById(skillId);
        if (tag == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "SKILL_TAG_NOT_FOUND", "技能标签不存在: " + skillId);
        }
        String desiredState = normalizeManualState(desiredStateRaw);
        if (isBlank(evidence)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "MISSING_EVIDENCE", "必须提供可核对的岗位原文证据");
        }
        boolean matchesText = (posting.jobDescription() != null && posting.jobDescription().contains(evidence))
                || (posting.originalJobName() != null && posting.originalJobName().contains(evidence));
        if (!matchesText) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "EVIDENCE_NOT_FOUND_IN_POSTING",
                    "提交的证据引文与当前岗位发布文本不一致");
        }

        SkillMapper.PostingSkillLinkRow existing = skillMapper.findPostingSkillLink(postingId, skillId);
        String actualState = existing == null ? "NONE" : existing.stateCode();
        if (!isBlank(expectedCurrentState) && !expectedCurrentState.trim().toUpperCase(Locale.ROOT).equals(actualState)) {
            throw new ApiException(HttpStatus.CONFLICT, "SKILL_CORRECTION_CONFLICT",
                    "标签状态已被其他操作变更（期望 " + expectedCurrentState + "，实际 " + actualState + "），请刷新后重试");
        }

        Long sourceRecordId = existing != null && existing.sourceRecordId() != null
                ? existing.sourceRecordId()
                : governanceMapper.findFirstSourceRecordIdByPosting(postingId);
        Long modelCfgId = existing == null ? null : existing.modelConfigVersionId();
        skillMapper.upsertPostingSkill(postingId, skillId, sourceRecordId, modelCfgId, evidence, desiredState);

        auditPublisher.publish(
                actor == null ? null : actor.userId(),
                "POSTING_SKILL_CORRECTION",
                "posting:" + postingId + ":skill:" + skillId,
                "SUCCESS",
                "from=" + actualState + " -> to=" + desiredState,
                true
        );
        bumpDashboardCacheVersion();
        return new PostingSkillsView(String.valueOf(postingId), loadPostingSkillViews(postingId), 0, List.of());
    }

    public JobView submitBatchJob(DataAuthPrincipal actor,
                                  BatchSkillExtractionCommand cmd,
                                  String idempotencyKey,
                                  String requestId) {
        if (cmd == null || isBlank(cmd.modelConfigVersionId())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MISSING_MODEL_CONFIG", "modelConfigVersionId 不能为空");
        }
        long modelConfigVersionId = parseRequiredLong(cmd.modelConfigVersionId(), "modelConfigVersionId");
        long actorId = actor == null ? 0L : actor.userId();

        List<Long> targetPostingIds = resolveTargetPostings(cmd);
        Map<String, Object> scopeMap = new LinkedHashMap<>();
        scopeMap.put("postingIds", targetPostingIds.stream().map(String::valueOf).toList());
        scopeMap.put("useModel", cmd.useModel() == null ? Boolean.TRUE : cmd.useModel());
        if (!isBlank(cmd.mappingModelConfigVersionId())) {
            scopeMap.put("mappingModelConfigVersionId", cmd.mappingModelConfigVersionId());
        }
        String scopeJson;
        try {
            scopeJson = objectMapper.writeValueAsString(scopeMap);
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SCOPE", "筛选条件序列化失败", ex);
        }

        String digestSource = "SKILL_JOB|" + modelConfigVersionId + "|" + scopeJson;
        return idempotencyService.executeIdempotent("skill-extraction-job", actorId, idempotencyKey, digestSource, JobView.class, () -> {
            LocalDateTime acceptedAt = LocalDateTime.now(CHINA_OFFSET);
            String reqId = requestId == null ? "" : requestId;
            SkillMapper.NewExtractionJobRow row = new SkillMapper.NewExtractionJobRow(
                    modelConfigVersionId, scopeJson, targetPostingIds.size(), acceptedAt, reqId.getBytes(StandardCharsets.UTF_8)
            );
            skillMapper.insertExtractionJob(row);
            dispatcher.dispatch(row.getId(), reqId);
            return toJobView(skillMapper.findJobById(row.getId()));
        });
    }

    public JobView getBatchJobStatus(long jobId) {
        SkillMapper.ExtractionJobRow row = skillMapper.findJobById(jobId);
        if (row == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "SKILL_JOB_NOT_FOUND", "批量技能抽取任务不存在: " + jobId);
        }
        return toJobView(row);
    }

    private int matchDictionaryOnly(long postingId, String jobDescription, Long sourceRecordId, List<SkillMapper.SkillTagRow> activeTags) {
        String lowerDesc = Normalizer.normalize(jobDescription, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        int count = 0;
        for (SkillMapper.SkillTagRow tag : activeTags) {
            String needle = normalizeTerm(tag.skillName());
            if (needle.isEmpty()) {
                continue;
            }
            int idx = lowerDesc.indexOf(needle);
            if (idx >= 0) {
                int end = Math.min(jobDescription.length(), idx + tag.skillName().length());
                String snippet = jobDescription.substring(Math.min(idx, jobDescription.length()), end);
                if (!jobDescription.contains(snippet) || snippet.isBlank()) {
                    snippet = tag.skillName();
                }
                upsertAutoLinkRespectingManual(postingId, tag.id(), sourceRecordId, null, snippet);
                count++;
            }
        }
        return count;
    }

    private void upsertAutoLinkRespectingManual(long postingId,
                                                long skillId,
                                                Long sourceRecordId,
                                                Long modelConfigVersionId,
                                                String evidence) {
        SkillMapper.PostingSkillLinkRow existing = skillMapper.findPostingSkillLink(postingId, skillId);
        if (existing != null && PROTECTED_MANUAL_STATES.contains(existing.stateCode())) {
            // Never overwrite manual decision with automated extraction
            return;
        }
        skillMapper.upsertPostingSkill(postingId, skillId, sourceRecordId, modelConfigVersionId, evidence, "AUTO_EXTRACTED");
    }

    private MappingSuggestion resolveViaT02(String mappingCfgId,
                                            AiServiceClient.ExtractedSkillItem item,
                                            List<SkillMapper.SkillTagRow> candidates) {
        List<AiServiceClient.TagCandidate> payloadCandidates = candidates.stream()
                .map(c -> new AiServiceClient.TagCandidate(String.valueOf(c.id()), c.skillName(), kindDisplayLabel(c.kindCode())))
                .toList();
        try {
            AiServiceClient.TagMappingSuggestion res = aiServiceClient.mapSkillTag(
                    mappingCfgId, item.skillName(), item.category(), item.evidence(), payloadCandidates);
            return new MappingSuggestion(item.skillName(), item.category(), item.evidence(),
                    res.suggestedSkillId(), res.reason());
        } catch (ApiException ex) {
            return new MappingSuggestion(item.skillName(), item.category(), item.evidence(), null,
                    "标签映射建议暂不可用（" + ex.getErrorCode() + "）：请人工核对后校正");
        }
    }

    private List<SkillMapper.SkillTagRow> findCandidates(String normRaw,
                                                         List<SkillMapper.SkillTagRow> exactMatches,
                                                         List<SkillMapper.SkillTagRow> sameCategoryTags) {
        if (exactMatches.size() > 1) {
            return exactMatches.stream().limit(10).toList();
        }
        return sameCategoryTags.stream()
                .filter(t -> {
                    String normTag = normalizeTerm(t.skillName());
                    return !normTag.isEmpty() && (normRaw.contains(normTag) || normTag.contains(normRaw));
                })
                .sorted(Comparator
                        .comparingInt((SkillMapper.SkillTagRow t) -> Math.abs(t.skillName().length() - normRaw.length()))
                        .thenComparingLong(SkillMapper.SkillTagRow::id))
                .limit(10)
                .toList();
    }

    private List<Long> resolveTargetPostings(BatchSkillExtractionCommand cmd) {
        if (cmd.postingIds() != null && !cmd.postingIds().isEmpty()) {
            List<Long> ids = new ArrayList<>();
            for (String s : cmd.postingIds()) {
                ids.add(parseRequiredLong(s, "postingIds"));
            }
            return ids;
        }
        return skillMapper.findActivePostingIdsForExtraction(cmd.limit() != null ? Math.min(cmd.limit(), 1000) : 200);
    }

    private SkillMapper.PostingTextRow requireActivePosting(long postingId) {
        SkillMapper.PostingTextRow posting = skillMapper.findPostingTextById(postingId);
        if (posting == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "POSTING_NOT_FOUND", "招聘发布不存在: " + postingId);
        }
        if (!"ACTIVE".equals(posting.recordState())) {
            throw new ApiException(HttpStatus.CONFLICT, "POSTING_NOT_ACTIVE", "该招聘发布已归并或停用: " + postingId);
        }
        return posting;
    }

    private List<PostingSkillItemView> loadPostingSkillViews(long postingId) {
        return skillMapper.findPostingSkills(postingId).stream()
                .map(r -> new PostingSkillItemView(
                        String.valueOf(r.skillId()),
                        r.skillName(),
                        kindDisplayLabel(r.kindCode()),
                        r.sourceRecordId() == null ? null : String.valueOf(r.sourceRecordId()),
                        r.modelConfigVersionId() == null ? null : String.valueOf(r.modelConfigVersionId()),
                        r.evidence(),
                        r.stateCode()
                ))
                .toList();
    }

    private void bumpDashboardCacheVersion() {
        try {
            redisTemplate.opsForValue().increment(DASHBOARD_CACHE_VERSION_KEY);
        } catch (Exception ignored) {
            // Redis cache eviction is best-effort
        }
    }

    public static String normalizeKindCode(String raw) {
        if (raw == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SKILL_KIND", "技能类别不能为空");
        }
        String trimmed = raw.trim();
        return switch (trimmed) {
            case "专业技能", "PROFESSIONAL_SKILL" -> "PROFESSIONAL_SKILL";
            case "开发工具", "DEV_TOOL" -> "DEV_TOOL";
            case "工程能力", "ENGINEERING_ABILITY" -> "ENGINEERING_ABILITY";
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SKILL_KIND", "不支持的技能类别: " + raw);
        };
    }

    private static String kindDisplayLabel(String kindCode) {
        return switch (kindCode) {
            case "PROFESSIONAL_SKILL" -> "专业技能";
            case "DEV_TOOL" -> "开发工具";
            case "ENGINEERING_ABILITY" -> "工程能力";
            default -> kindCode;
        };
    }

    private static String normalizeManualState(String raw) {
        if (isBlank(raw)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SKILL_STATE", "目标状态 desiredState 不能为空");
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if ("CONFIRMED".equals(upper) || "MANUAL_CONFIRMED".equals(upper)) {
            return "MANUAL_CONFIRMED";
        }
        if ("REJECTED".equals(upper) || "MANUAL_REJECTED".equals(upper)) {
            return "MANUAL_REJECTED";
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SKILL_STATE", "仅支持校正为 MANUAL_CONFIRMED 或 MANUAL_REJECTED");
    }

    private static String normalizeTerm(String s) {
        if (s == null) {
            return "";
        }
        String nfkc = Normalizer.normalize(s, Normalizer.Form.NFKC).trim();
        return MULTI_WS.matcher(nfkc).replaceAll(" ").toLowerCase(Locale.ROOT);
    }

    static JobView toJobView(SkillMapper.ExtractionJobRow row) {
        String msg = row.failureReason();
        if (isBlank(msg)) {
            msg = "SUCCEEDED".equals(row.stateCode()) ? "批量技能抽取完成" : "批量技能抽取任务已受理";
        }
        return new JobView(
                String.valueOf(row.id()),
                row.stateCode(),
                new JobView.Progress(row.totalCount(), row.processedCount(), row.failedCount()),
                toOffset(row.acceptedAt()),
                toOffset(row.startedAt()),
                toOffset(row.finishedAt()),
                row.failureCode(),
                msg,
                row.requestId()
        );
    }

    private static OffsetDateTime toOffset(LocalDateTime dt) {
        return dt == null ? null : OffsetDateTime.of(dt, CHINA_OFFSET);
    }

    private static SkillTagView toTagView(SkillMapper.SkillTagRow r) {
        return new SkillTagView(String.valueOf(r.id()), r.skillCode(), r.skillName(), r.kindCode(), r.stateCode());
    }

    private static long parseRequiredLong(String raw, String field) {
        try {
            return Long.parseLong(raw.trim());
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", field + " 格式无效");
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    public record SkillTagView(String skillId, String skillCode, String skillName, String kindCode, String stateCode) {}
    public record PostingSkillItemView(String skillId, String skillName, String category, String sourceRecordId,
                                       String modelConfigVersionId, String evidence, String stateCode) {}
    public record MappingSuggestion(String rawSkillName, String category, String evidence,
                                    String suggestedSkillId, String reason) {}
    public record PostingSkillsView(String postingId, List<PostingSkillItemView> skills,
                                    int extractedCount, List<MappingSuggestion> mappingSuggestions) {}
    public record BatchSkillExtractionCommand(String modelConfigVersionId, String mappingModelConfigVersionId,
                                              List<String> postingIds, Boolean useModel, Integer limit) {}
}
