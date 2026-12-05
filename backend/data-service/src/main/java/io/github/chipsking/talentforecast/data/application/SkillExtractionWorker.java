package io.github.chipsking.talentforecast.data.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.data.domain.ApiException;
import io.github.chipsking.talentforecast.data.domain.TransientIngestionException;
import io.github.chipsking.talentforecast.data.infrastructure.mq.CrossServiceAuditPublisher;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.SkillMapper;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

@Component
public class SkillExtractionWorker {

    private static final ZoneOffset CHINA_OFFSET = ZoneOffset.ofHours(8);

    private final SkillMapper skillMapper;
    private final SkillExtractionService extractionService;
    private final CrossServiceAuditPublisher auditPublisher;
    private final ObjectMapper objectMapper;

    public SkillExtractionWorker(SkillMapper skillMapper,
                                 SkillExtractionService extractionService,
                                 CrossServiceAuditPublisher auditPublisher,
                                 ObjectMapper objectMapper) {
        this.skillMapper = skillMapper;
        this.extractionService = extractionService;
        this.auditPublisher = auditPublisher;
        this.objectMapper = objectMapper;
    }

    public void executeJob(long jobId, String requestId) {
        LocalDateTime claimedStartedAt = LocalDateTime.now(CHINA_OFFSET).truncatedTo(ChronoUnit.MILLIS);
        int claimed = skillMapper.claimJobForExecution(jobId, claimedStartedAt);
        if (claimed == 0) {
            return;
        }

        SkillMapper.ExtractionJobRow job = skillMapper.findJobById(jobId);
        int processed = 0;
        int failed = 0;

        try {
            JsonNode scope = objectMapper.readTree(job.filterScopeJson());
            List<Long> postingIds = new ArrayList<>();
            if (scope.has("postingIds") && scope.get("postingIds").isArray()) {
                for (JsonNode n : scope.get("postingIds")) {
                    postingIds.add(Long.parseLong(n.asText()));
                }
            }
            boolean useModel = !scope.has("useModel") || scope.get("useModel").asBoolean(true);
            String mappingCfgId = scope.hasNonNull("mappingModelConfigVersionId")
                    ? scope.get("mappingModelConfigVersionId").asText()
                    : null;

            for (Long postingId : postingIds) {
                try {
                    extractionService.extractForPosting(
                            null,
                            postingId,
                            String.valueOf(job.modelConfigVersionId()),
                            mappingCfgId,
                            useModel
                    );
                    processed++;
                } catch (ApiException ex) {
                    if (ex.getStatus().value() == 503 || ex.getStatus().value() == 504) {
                        throw new TransientIngestionException("AI 依赖暂不可用或超时，等待重投重试", ex);
                    }
                    failed++;
                }
                skillMapper.updateJobProgress(jobId, claimedStartedAt, processed, failed);
            }

            skillMapper.completeJobSucceeded(jobId, claimedStartedAt, LocalDateTime.now(CHINA_OFFSET), processed, failed);
            auditPublisher.publish(null, "SKILL_EXTRACTION_JOB_SUCCEEDED", "skillJob:" + jobId, "SUCCESS",
                    "processed=" + processed + ", failed=" + failed, false);
        } catch (TransientIngestionException ex) {
            skillMapper.rollbackJobToQueued(jobId, claimedStartedAt);
            throw ex;
        } catch (Exception ex) {
            String msg = ex.getMessage() == null ? "批量技能抽取执行失败" : ex.getMessage();
            if (msg.length() > 500) {
                msg = msg.substring(0, 500);
            }
            skillMapper.completeJobFailed(jobId, claimedStartedAt, "SKILL_JOB_FAILED", msg,
                    LocalDateTime.now(CHINA_OFFSET), processed, failed);
        }
    }
}
