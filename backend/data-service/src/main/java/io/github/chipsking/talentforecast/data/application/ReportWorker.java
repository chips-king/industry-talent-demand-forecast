package io.github.chipsking.talentforecast.data.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.data.domain.ApiException;
import io.github.chipsking.talentforecast.data.domain.TransientIngestionException;
import io.github.chipsking.talentforecast.data.infrastructure.http.AiServiceClient;
import io.github.chipsking.talentforecast.data.infrastructure.mq.CrossServiceAuditPublisher;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.ReportMapper;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Implements: REQ-10, AC-10, D-05
@Component
public class ReportWorker {

    private final ReportMapper reportMapper;
    private final AiServiceClient aiServiceClient;
    private final CrossServiceAuditPublisher auditPublisher;
    private final ObjectMapper objectMapper;

    public ReportWorker(ReportMapper reportMapper,
                        AiServiceClient aiServiceClient,
                        CrossServiceAuditPublisher auditPublisher,
                        ObjectMapper objectMapper) {
        this.reportMapper = reportMapper;
        this.aiServiceClient = aiServiceClient;
        this.auditPublisher = auditPublisher;
        this.objectMapper = objectMapper;
    }

    public void executeReport(long reportId, String requestId) {
        if (reportMapper.claimQueuedReport(reportId) == 0) {
            return;
        }
        ReportMapper.ReportRow report = reportMapper.findReportById(reportId);
        try {
            JsonNode basis = objectMapper.readTree(report.basisJson());
            String modelCfgId = basis.path("modelConfigVersionId").asText("");
            List<Map<String, String>> facts = objectMapper.convertValue(
                    basis.path("facts"), new TypeReference<>() {});
            if (facts == null || facts.isEmpty()) {
                reportMapper.completeReportFailed(reportId, "缺少已核验事实白名单，无法生成 AI 摘要");
                return;
            }

            Map<String, String> factById = new LinkedHashMap<>();
            for (Map<String, String> f : facts) {
                factById.put(f.get("factId"), f.get("statement"));
            }

            JsonNode aiResp = aiServiceClient.selectReportSummaryFacts(modelCfgId, facts);
            JsonNode idsNode = aiResp.path("factIds");
            if (!idsNode.isArray() || idsNode.isEmpty()) {
                // T05-02: empty factIds in AI summary mode fails cleanly instead of fabricating summary
                reportMapper.completeReportFailed(reportId, "摘要模型返回空事实集合，未能形成可用摘要");
                return;
            }

            Set<String> seen = new LinkedHashSet<>();
            StringBuilder summary = new StringBuilder();
            summary.append(report.title()).append("\n\n【AI 精选核验摘要】\n");
            for (JsonNode idNode : idsNode) {
                String fid = idNode.asText("");
                String stmt = factById.get(fid);
                if (stmt == null) {
                    reportMapper.completeReportFailed(reportId, "摘要模型返回越界 factId: " + fid);
                    return;
                }
                if (!seen.add(fid)) {
                    reportMapper.completeReportFailed(reportId, "摘要模型返回重复 factId: " + fid);
                    return;
                }
                summary.append("- [").append(fid).append("] ").append(stmt).append("\n");
            }
            summary.append("\n【全量核验依据明细】\n");
            for (Map<String, String> f : facts) {
                summary.append("- [").append(f.get("factId")).append("] ").append(f.get("statement")).append("\n");
            }

            reportMapper.completeReportSucceeded(reportId, summary.toString());
            auditPublisher.publish(report.authorId(), "REPORT_AI_SUMMARY_SUCCEEDED", "report:" + reportId,
                    "SUCCESS", "selectedFacts=" + seen.size() + ", requestId=" + requestId, false);
        } catch (ApiException ex) {
            if (ex.getStatus().value() == 503 || ex.getStatus().value() == 504) {
                reportMapper.rollbackReportToQueued(reportId);
                throw new TransientIngestionException("AI 摘要依赖暂不可用，退回 QUEUED 重试", ex);
            }
            reportMapper.completeReportFailed(reportId, ex.getErrorCode() + ": " + ex.getMessage());
            auditPublisher.publish(report.authorId(), "REPORT_AI_SUMMARY_FAILED", "report:" + reportId,
                    "FAILURE", ex.getErrorCode() + ":" + ex.getMessage(), false);
        } catch (TransientIngestionException ex) {
            reportMapper.rollbackReportToQueued(reportId);
            throw ex;
        } catch (Exception ex) {
            String msg = ex.getMessage() == null ? "AI 摘要生成失败" : ex.getMessage();
            reportMapper.completeReportFailed(reportId, msg.length() > 500 ? msg.substring(0, 500) : msg);
        }
    }
}
