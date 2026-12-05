package io.github.chipsking.talentforecast.data.application;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.data.domain.ApiException;
import io.github.chipsking.talentforecast.data.domain.DataAuthPrincipal;
import io.github.chipsking.talentforecast.data.infrastructure.export.ReportExportRenderer;
import io.github.chipsking.talentforecast.data.infrastructure.http.AiServiceClient;
import io.github.chipsking.talentforecast.data.infrastructure.mq.CrossServiceAuditPublisher;
import io.github.chipsking.talentforecast.data.infrastructure.mq.ReportDispatcher;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.AnalyticsMapper;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.ForecastMapper;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.ReportMapper;
import io.github.chipsking.talentforecast.data.infrastructure.redis.RedisIdempotencyService;
import io.github.chipsking.talentforecast.data.interfaces.web.PageView;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// Implements: REQ-10, AC-10, D-05, D-08
@Service
public class ReportService {

    private final ReportMapper reportMapper;
    private final AnalyticsMapper analyticsMapper;
    private final ForecastMapper forecastMapper;
    private final AiServiceClient aiServiceClient;
    private final ReportDispatcher reportDispatcher;
    private final ReportExportRenderer exportRenderer;
    private final CrossServiceAuditPublisher auditPublisher;
    private final RedisIdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    public ReportService(ReportMapper reportMapper,
                         AnalyticsMapper analyticsMapper,
                         ForecastMapper forecastMapper,
                         AiServiceClient aiServiceClient,
                         ReportDispatcher reportDispatcher,
                         ReportExportRenderer exportRenderer,
                         CrossServiceAuditPublisher auditPublisher,
                         RedisIdempotencyService idempotencyService,
                         ObjectMapper objectMapper) {
        this.reportMapper = reportMapper;
        this.analyticsMapper = analyticsMapper;
        this.forecastMapper = forecastMapper;
        this.aiServiceClient = aiServiceClient;
        this.reportDispatcher = reportDispatcher;
        this.exportRenderer = exportRenderer;
        this.auditPublisher = auditPublisher;
        this.idempotencyService = idempotencyService;
        this.objectMapper = objectMapper;
    }

    public PageView<ReportView> listReports(String reportKind, Integer reportYear, String cursor, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        Long cursorId = parseOptionalLong(cursor, "cursor");
        String normKind = isBlank(reportKind) ? null : reportKind.trim().toUpperCase(Locale.ROOT);
        List<ReportMapper.ReportRow> rows = reportMapper.queryReports(normKind, reportYear, cursorId, safeLimit + 1);
        boolean hasMore = rows.size() > safeLimit;
        List<ReportMapper.ReportRow> pageRows = hasMore ? rows.subList(0, safeLimit) : rows;
        long total = reportMapper.countReports(normKind, reportYear);
        String nextCursor = hasMore ? String.valueOf(pageRows.get(pageRows.size() - 1).id()) : null;
        return new PageView<>(pageRows.stream().map(this::toView).toList(), nextCursor, total);
    }

    public ReportCreationResult createReport(DataAuthPrincipal actor, CreateReportCommand cmd, String requestId) {
        return createReport(actor, cmd, null, requestId);
    }

    public ReportCreationResult createReport(DataAuthPrincipal actor,
                                             CreateReportCommand cmd,
                                             String idempotencyKey,
                                             String requestId) {
        if (cmd == null || isBlank(cmd.title()) || isBlank(cmd.reportKind())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REPORT_REQUEST", "报告标题与类型不能为空");
        }
        String kind = cmd.reportKind().trim().toUpperCase(Locale.ROOT);
        if (!"REGULAR".equals(kind) && !"ANNUAL".equals(kind)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REPORT_KIND", "reportKind 必须为 REGULAR 或 ANNUAL");
        }
        boolean useAiSummary = Boolean.TRUE.equals(cmd.enableAiSummary());
        LocalDate scopeFrom = parseOptionalScopeDate(cmd.scope(), "dateFrom");
        LocalDate scopeTo = parseOptionalScopeDate(cmd.scope(), "dateTo");
        LocalDate resolvedFrom = cmd.dateFrom() != null ? cmd.dateFrom() : scopeFrom;
        LocalDate resolvedTo = cmd.dateTo() != null ? cmd.dateTo() : scopeTo;
        long authorId = actor == null ? 0L : actor.userId();

        String digestSource = "REPORT|" + kind + "|" + cmd.reportYear() + "|" + cmd.title().trim()
                + "|" + cmd.forecastRunId() + "|" + resolvedFrom + "|" + resolvedTo
                + "|" + useAiSummary + "|" + cmd.modelConfigVersionId() + "|" + serializeJson(cmd.scope());

        return idempotencyService.executeIdempotent("report-create", authorId, idempotencyKey, digestSource,
                ReportCreationResult.class, () -> doCreateReport(actor, authorId, kind, cmd, resolvedFrom, resolvedTo, useAiSummary, requestId));
    }

    private ReportCreationResult doCreateReport(DataAuthPrincipal actor,
                                                long authorId,
                                                String kind,
                                                CreateReportCommand cmd,
                                                LocalDate effectiveFrom,
                                                LocalDate effectiveTo,
                                                boolean useAiSummary,
                                                String requestId) {
        Long forecastRunId = parseOptionalLong(cmd.forecastRunId(), "forecastRunId");
        ForecastMapper.ForecastRunRow linkedRun = null;
        if (forecastRunId != null) {
            linkedRun = forecastMapper.findRunById(forecastRunId);
            if (linkedRun == null) {
                throw new ApiException(HttpStatus.NOT_FOUND, "FORECAST_RUN_NOT_FOUND", "关联预测任务不存在: " + forecastRunId);
            }
            if (!"SUCCEEDED".equals(linkedRun.stateCode())) {
                throw new ApiException(HttpStatus.CONFLICT, "FORECAST_RUN_NOT_READY", "关联预测任务尚未成功完成");
            }
        }

        LocalDate dateFrom = cmd.reportYear() != null ? LocalDate.of(cmd.reportYear(), 1, 1) : effectiveFrom;
        LocalDate dateTo = cmd.reportYear() != null ? LocalDate.of(cmd.reportYear(), 12, 31) : effectiveTo;
        AnalyticsMapper.FilterParams filter = new AnalyticsMapper.FilterParams(
                null, null, null, null, null, dateFrom, dateTo);
        List<Map<String, String>> facts = collectVerifiedFacts(kind, cmd.reportYear(), filter, linkedRun);

        if (!useAiSummary) {
            Map<String, Object> basis = new LinkedHashMap<>();
            basis.put("reportKind", kind);
            basis.put("reportYear", cmd.reportYear());
            basis.put("enableAiSummary", false);
            if (cmd.scope() != null && !cmd.scope().isEmpty()) {
                basis.put("scope", cmd.scope());
            }
            basis.put("facts", facts);
            String content = buildStandardReportBody(cmd.title().trim(), facts);
            ReportMapper.NewReportRow row = new ReportMapper.NewReportRow(
                    forecastRunId, authorId, kind, cmd.reportYear(), cmd.title().trim(),
                    serializeJson(basis), content, "SUCCEEDED", null
            );
            reportMapper.insertReport(row);
            auditPublisher.publish(authorId, "REPORT_CREATED", "report:" + row.getId(), "SUCCESS",
                    "mode=REGULAR_SYNC", false);
            return new ReportCreationResult(false, toView(reportMapper.findReportById(row.getId())));
        }

        // Async AI-summary path: validate facts (>=1 -> else 422) AND active model config (else 503 per T05-04) BEFORE queuing
        if (facts.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "MISSING_REPORT_FACTS",
                    "当前报告范围缺少可核验统计或预测事实，无法生成 AI 摘要（Fail-Fast）");
        }
        if (isBlank(cmd.modelConfigVersionId())) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MODEL_UNAVAILABLE",
                    "启用 AI 摘要必须指定已登记的 REPORT_SUMMARY 模型配置版本");
        }
        JsonNode cfgNode;
        try {
            cfgNode = aiServiceClient.getModelConfigVersion(cmd.modelConfigVersionId().trim());
        } catch (ApiException ex) {
            if (ex.getStatus() == HttpStatus.NOT_FOUND || ex.getStatus().is4xxClientError()) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MODEL_UNAVAILABLE",
                        "摘要模型配置不可用或未启用: " + cmd.modelConfigVersionId(), ex);
            }
            throw ex;
        }
        if (!"ACTIVE".equalsIgnoreCase(cfgNode.path("stateCode").asText())
                || !"REPORT_SUMMARY".equalsIgnoreCase(cfgNode.path("capabilityCode").asText())) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MODEL_UNAVAILABLE",
                    "模型配置未启用或非 REPORT_SUMMARY 能力类型");
        }

        Map<String, Object> basis = new LinkedHashMap<>();
        basis.put("reportKind", kind);
        basis.put("reportYear", cmd.reportYear());
        basis.put("enableAiSummary", true);
        if (cmd.scope() != null && !cmd.scope().isEmpty()) {
            basis.put("scope", cmd.scope());
        }
        basis.put("modelConfigVersionId", cmd.modelConfigVersionId().trim());
        basis.put("facts", facts);

        ReportMapper.NewReportRow row = new ReportMapper.NewReportRow(
                forecastRunId, authorId, kind, cmd.reportYear(), cmd.title().trim(),
                serializeJson(basis), "AI 摘要异步生成中，请稍后刷新查看。", "QUEUED", null
        );
        reportMapper.insertReport(row);
        reportDispatcher.dispatch(row.getId(), requestId);
        return new ReportCreationResult(true, toView(reportMapper.findReportById(row.getId())));
    }

    public ReportView getReport(long reportId) {
        ReportMapper.ReportRow row = reportMapper.findReportById(reportId);
        if (row == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "REPORT_NOT_FOUND", "报告不存在: " + reportId);
        }
        return toView(row);
    }

    public ReportExportRenderer.ExportedFile exportReport(DataAuthPrincipal actor, long reportId, String format) {
        ReportMapper.ReportRow row = reportMapper.findReportById(reportId);
        if (row == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "REPORT_NOT_FOUND", "报告不存在: " + reportId);
        }
        if (!"SUCCEEDED".equals(row.stateCode())) {
            throw new ApiException(HttpStatus.CONFLICT, "REPORT_NOT_READY",
                    "仅 stateCode='SUCCEEDED' 的报告允许导出（当前状态：" + row.stateCode() + "）");
        }
        ReportExportRenderer.ExportedFile exported = exportRenderer.render(row, format);
        auditPublisher.publish(actor == null ? null : actor.userId(), "REPORT_EXPORTED",
                "report:" + reportId, "SUCCESS", "format=" + format, false);
        return exported;
    }

    private List<Map<String, String>> collectVerifiedFacts(String kind,
                                                           Integer reportYear,
                                                           AnalyticsMapper.FilterParams filter,
                                                           ForecastMapper.ForecastRunRow linkedRun) {
        List<Map<String, String>> facts = new ArrayList<>();
        AnalyticsMapper.SummaryStats stats = analyticsMapper.summarizePostings(filter);
        int idx = 1;
        if (stats != null && stats.totalCount() > 0) {
            String scopeDesc = reportYear != null ? reportYear + " 年度" : "全量统计窗口";
            facts.add(Map.of(
                    "factId", "F" + (idx++),
                    "statement", scopeDesc + "长三角软件与信息技术服务业去重有效招聘发布共 " + stats.totalCount() + " 条。"
            ));
            if (stats.avgSalaryMin() != null || stats.avgSalaryMax() != null) {
                facts.add(Map.of(
                        "factId", "F" + (idx++),
                        "statement", scopeDesc + "岗位平均月薪区间为 "
                                + (stats.avgSalaryMin() != null ? stats.avgSalaryMin().toPlainString() : "-")
                                + "～"
                                + (stats.avgSalaryMax() != null ? stats.avgSalaryMax().toPlainString() : "-")
                                + " 元/月。"
                ));
            }
            List<AnalyticsMapper.JobRankRow> topJobs = analyticsMapper.queryTopJobs(filter);
            if (!topJobs.isEmpty()) {
                AnalyticsMapper.JobRankRow top = topJobs.get(0);
                facts.add(Map.of(
                        "factId", "F" + (idx++),
                        "statement", "实际观测热门标准岗位居首为“" + top.jobName() + "”，发布数 " + top.postingCount() + " 条。"
                ));
            }
            List<AnalyticsMapper.SkillRankRow> topSkills = analyticsMapper.queryTopSkills(filter);
            if (!topSkills.isEmpty()) {
                AnalyticsMapper.SkillRankRow ts = topSkills.get(0);
                facts.add(Map.of(
                        "factId", "F" + (idx++),
                        "statement", "已标定技能需求居首为“" + ts.skillName() + "”，关联岗位 " + ts.postingCount() + " 条。"
                ));
            }
        }
        if (linkedRun != null) {
            List<ForecastMapper.ForecastResultRow> fResults = forecastMapper.findResultsByRunId(linkedRun.id());
            if (!fResults.isEmpty()) {
                ForecastMapper.ForecastResultRow r0 = fResults.get(0);
                String targetLabel = r0.standardJobName() != null ? r0.standardJobName() : "软件服务业整体";
                String alertPart = r0.alertCode() != null ? "（触发 " + r0.alertCode() + " 预警）" : "";
                facts.add(Map.of(
                        "factId", "F" + (idx++),
                        "statement", "预测结果（非实测，来自预测任务 #" + linkedRun.id() + "）："
                                + targetLabel + " 在目标期 " + r0.periodStart() + " 至 " + r0.periodEnd()
                                + " 预测需求值为 " + r0.metricValue().stripTrailingZeros().toPlainString() + " 条" + alertPart + "。"
                ));
            }
        }
        return facts;
    }

    static String buildStandardReportBody(String title, List<Map<String, String>> facts) {
        StringBuilder sb = new StringBuilder();
        sb.append(title).append("\n\n【核验事实汇总】\n");
        if (facts.isEmpty()) {
            sb.append("当前统计窗口暂无符合长三角与软件服务业口径的观测记录。\n");
        } else {
            for (Map<String, String> f : facts) {
                sb.append("- [").append(f.get("factId")).append("] ").append(f.get("statement")).append("\n");
            }
        }
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private ReportView toView(ReportMapper.ReportRow row) {
        Map<String, Object> basis = Map.of();
        if (!isBlank(row.basisJson())) {
            try {
                basis = objectMapper.readValue(row.basisJson(), Map.class);
            } catch (Exception ignored) {
            }
        }
        return new ReportView(
                String.valueOf(row.id()),
                row.forecastRunId() == null ? null : String.valueOf(row.forecastRunId()),
                String.valueOf(row.authorId()),
                row.reportKind(),
                row.reportYear(),
                row.title(),
                basis,
                row.reportContent(),
                row.stateCode(),
                row.failureReason()
        );
    }

    private String serializeJson(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "SERIALIZATION_ERROR", "JSON 序列化失败", ex);
        }
    }

    private static Long parseOptionalLong(String raw, String field) {
        if (isBlank(raw)) return null;
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", field + " 格式无效");
        }
    }

    private static LocalDate parseOptionalScopeDate(Map<String, Object> scope, String key) {
        if (scope == null || !scope.containsKey(key) || scope.get(key) == null) {
            return null;
        }
        String raw = String.valueOf(scope.get(key)).trim();
        if (raw.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(raw);
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", "scope." + key + " 日期格式无效");
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    public record CreateReportCommand(
            String title,
            String reportKind,
            Integer reportYear,
            String forecastRunId,
            Map<String, Object> scope,
            LocalDate dateFrom,
            LocalDate dateTo,
            @JsonAlias("useAiSummary") Boolean enableAiSummary,
            String modelConfigVersionId
    ) {}

    public record ReportView(
            String reportId,
            String forecastRunId,
            String authorId,
            String reportKind,
            Integer reportYear,
            String title,
            Map<String, Object> basis,
            String reportContent,
            String stateCode,
            String failureReason
    ) {}

    public record ReportCreationResult(boolean asyncAccepted, ReportView view) {}
}
