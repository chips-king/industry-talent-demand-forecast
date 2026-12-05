package io.github.chipsking.talentforecast.data.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.data.domain.ApiException;
import io.github.chipsking.talentforecast.data.domain.DataAuthPrincipal;
import io.github.chipsking.talentforecast.data.domain.RecruitmentFieldParser;
import io.github.chipsking.talentforecast.data.infrastructure.http.AiServiceClient;
import io.github.chipsking.talentforecast.data.infrastructure.http.UserConfigClient;
import io.github.chipsking.talentforecast.data.infrastructure.mq.ForecastDispatcher;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.ForecastMapper;
import io.github.chipsking.talentforecast.data.infrastructure.redis.RedisIdempotencyService;
import io.github.chipsking.talentforecast.data.interfaces.web.JobView;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

// Implements: REQ-05, AC-05, D-05, D-08
@Service
public class ForecastService {

    private static final ZoneOffset CHINA_OFFSET = ZoneOffset.ofHours(8);

    private final ForecastMapper forecastMapper;
    private final UserConfigClient userConfigClient;
    private final AiServiceClient aiServiceClient;
    private final RedisIdempotencyService idempotencyService;
    private final ForecastDispatcher dispatcher;
    private final ObjectMapper objectMapper;

    public ForecastService(ForecastMapper forecastMapper,
                           UserConfigClient userConfigClient,
                           AiServiceClient aiServiceClient,
                           RedisIdempotencyService idempotencyService,
                           ForecastDispatcher dispatcher,
                           ObjectMapper objectMapper) {
        this.forecastMapper = forecastMapper;
        this.userConfigClient = userConfigClient;
        this.aiServiceClient = aiServiceClient;
        this.idempotencyService = idempotencyService;
        this.dispatcher = dispatcher;
        this.objectMapper = objectMapper;
    }

    public JobView submitForecastRun(DataAuthPrincipal actor,
                                      ForecastRunCommand cmd,
                                      String idempotencyKey,
                                      String requestId) {
        long modelCfgId = cmd == null || isBlank(cmd.modelConfigVersionId())
                ? 1L
                : parseRequiredLong(cmd.modelConfigVersionId(), "modelConfigVersionId");
        int horizonMonths = cmd == null || cmd.horizonMonths() == null ? 1 : Math.max(1, Math.min(cmd.horizonMonths(), 12));
        Long standardJobId = cmd == null ? null : parseOptionalLong(cmd.standardJobId(), "standardJobId");
        Long regionId = cmd == null ? null : parseOptionalLong(cmd.regionId(), "regionId");
        LocalDate dateFrom = cmd == null ? null : cmd.dateFrom();
        LocalDate dateTo = cmd == null ? null : cmd.dateTo();
        String groupBy = (cmd == null || isBlank(cmd.groupBy())) ? "AGGREGATE" : cmd.groupBy().trim().toUpperCase();

        int minPeriods = readIntConfig("forecast.min_periods", 3);
        BigDecimal momThreshold = readDecimalConfig("forecast.alert.mom_change_threshold", new BigDecimal("0.20"));

        ForecastMapper.DateBoundsRow bounds = forecastMapper.queryObservedDateBounds(standardJobId, regionId, dateFrom, dateTo);
        if (bounds == null || bounds.totalCount() == 0 || bounds.minDate() == null || bounds.maxDate() == null) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INSUFFICIENT_FORECAST_PERIODS",
                    "所选范围暂无有效观测数据，至少需要 " + minPeriods + " 个连续有效观测月");
        }

        List<Map<String, Object>> seriesList = buildObservedSeries(groupBy, standardJobId, regionId, dateFrom, dateTo, minPeriods);
        if (seriesList.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INSUFFICIENT_FORECAST_PERIODS",
                    "所选维度有效观测月数不足 " + minPeriods + " 个连续自然月");
        }

        Map<String, Object> inputScope = new LinkedHashMap<>();
        inputScope.put("groupBy", groupBy);
        inputScope.put("horizonMonths", horizonMonths);
        inputScope.put("minPeriods", minPeriods);
        inputScope.put("momAlertThreshold", momThreshold);
        inputScope.put("observedStartDate", bounds.minDate().toString());
        inputScope.put("observedEndDate", bounds.maxDate().toString());
        inputScope.put("totalObservedPostings", bounds.totalCount());
        if (standardJobId != null) inputScope.put("standardJobId", String.valueOf(standardJobId));
        if (regionId != null) inputScope.put("regionId", String.valueOf(regionId));
        if (dateFrom != null) inputScope.put("dateFrom", dateFrom.toString());
        if (dateTo != null) inputScope.put("dateTo", dateTo.toString());
        inputScope.put("seriesList", seriesList);

        String scopeJson = serializeJson(inputScope);
        long actorId = actor == null ? 0L : actor.userId();
        String digestSource = "FORECAST|" + modelCfgId + "|" + scopeJson;

        return idempotencyService.executeIdempotent("forecast-run", actorId, idempotencyKey, digestSource, JobView.class, () -> {
            LocalDateTime acceptedAt = LocalDateTime.now(CHINA_OFFSET);
            String reqId = requestId == null ? "" : requestId;
            ForecastMapper.NewForecastRunRow row = new ForecastMapper.NewForecastRunRow(
                    modelCfgId, scopeJson, acceptedAt, reqId.getBytes(StandardCharsets.UTF_8)
            );
            forecastMapper.insertForecastRun(row);
            dispatcher.dispatch(row.getId(), reqId);
            return toJobView(forecastMapper.findRunById(row.getId()));
        });
    }

    public JobView getRunStatus(long runId) {
        ForecastMapper.ForecastRunRow row = forecastMapper.findRunById(runId);
        if (row == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "FORECAST_RUN_NOT_FOUND", "预测任务不存在: " + runId);
        }
        return toJobView(row);
    }

    public ForecastResultsView getRunResults(long runId) {
        return getRunResults(runId, null, null, 100);
    }

    public ForecastResultsView getRunResults(long runId, String range, String cursorStr, int limit) {
        ForecastMapper.ForecastRunRow run = forecastMapper.findRunById(runId);
        if (run == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "FORECAST_RUN_NOT_FOUND", "预测任务不存在: " + runId);
        }
        if (!"SUCCEEDED".equals(run.stateCode())) {
            throw new ApiException(HttpStatus.CONFLICT, "FORECAST_RUN_NOT_READY",
                    "预测任务尚未成功完成（当前状态：" + run.stateCode() + "）");
        }
        int safeLimit = Math.max(1, Math.min(limit, 500));
        Long cursor = parseOptionalLong(cursorStr, "cursor");
        LocalDate[] rangeBounds = parsePeriodRange(range);
        List<ForecastMapper.ForecastResultRow> rows = forecastMapper.findResultsByRunIdPaged(
                runId, rangeBounds[0], rangeBounds[1], cursor, safeLimit + 1);
        boolean hasMore = rows.size() > safeLimit;
        List<ForecastMapper.ForecastResultRow> pageRows = hasMore ? rows.subList(0, safeLimit) : rows;
        String nextCursor = hasMore ? String.valueOf(pageRows.get(pageRows.size() - 1).id()) : null;

        Map<String, Object> scopeMap = parseScopeMap(run.inputScopeJson());
        List<ForecastResultItemView> items = pageRows.stream()
                .map(r -> new ForecastResultItemView(
                        String.valueOf(r.id()),
                        r.standardJobId() == null ? null : String.valueOf(r.standardJobId()),
                        r.standardJobName(),
                        r.skillId() == null ? null : String.valueOf(r.skillId()),
                        r.skillName(),
                        r.regionId() == null ? null : String.valueOf(r.regionId()),
                        r.regionName(),
                        r.periodStart().toString(),
                        r.periodEnd().toString(),
                        r.metricCode(),
                        r.metricValue(),
                        r.rankNo(),
                        r.alertCode(),
                        parseScopeMap(r.alertBasisJson())
                ))
                .toList();
        return new ForecastResultsView(
                String.valueOf(run.id()),
                String.valueOf(run.modelConfigVersionId()),
                scopeMap,
                items,
                nextCursor
        );
    }

    public ForecastEvaluationView evaluateRun(long runId, ForecastEvaluationCommand cmd) {
        ForecastMapper.ForecastRunRow run = forecastMapper.findRunById(runId);
        if (run == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "FORECAST_RUN_NOT_FOUND", "预测任务不存在: " + runId);
        }
        if (!"SUCCEEDED".equals(run.stateCode())) {
            throw new ApiException(HttpStatus.CONFLICT, "FORECAST_RUN_NOT_READY", "仅已完成的预测任务可执行留出评估");
        }
        if (cmd == null || isBlank(cmd.cutoffMonth())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MISSING_CUTOFF_MONTH", "留出评估必须提供训练截止月份 cutoffMonth (YYYY-MM)");
        }
        YearMonth cutoff = YearMonth.parse(cmd.cutoffMonth().trim());
        int minPeriods = readIntConfig("forecast.min_periods", 3);

        JsonNode scope = parseJsonNode(run.inputScopeJson());
        List<Map<String, Object>> evalSeries = new ArrayList<>();
        if (scope.has("seriesList") && scope.get("seriesList").isArray()) {
            for (JsonNode s : scope.get("seriesList")) {
                List<Map<String, Object>> trainObs = new ArrayList<>();
                List<Map<String, Object>> holdoutObs = new ArrayList<>();
                for (JsonNode obs : s.path("observations")) {
                    YearMonth m = YearMonth.parse(obs.path("month").asText());
                    Map<String, Object> pt = Map.of("month", m.toString(), "value", obs.path("value").asDouble());
                    if (!m.isAfter(cutoff)) {
                        trainObs.add(pt);
                    } else if (isBlank(cmd.holdoutMonth()) || m.toString().equals(cmd.holdoutMonth().trim())) {
                        holdoutObs.add(pt);
                    }
                }
                if (trainObs.size() >= minPeriods) {
                    evalSeries.add(Map.of(
                            "dimensionKey", s.path("dimensionKey").asText(),
                            "trainObservations", trainObs,
                            "holdoutActuals", holdoutObs
                    ));
                }
            }
        }

        BigDecimal mae = null;
        int pairCount = 0;
        String detailNote;
        if (evalSeries.isEmpty()) {
            detailNote = "训练截止月 " + cutoff + " 前有效观测月数不足 " + minPeriods + " 期，无法配对计算 MAE";
        } else {
            JsonNode aiEval = aiServiceClient.evaluateForecastHoldout(
                    String.valueOf(run.modelConfigVersionId()), evalSeries, minPeriods);
            pairCount = aiEval.path("pairCount").asInt(0);
            mae = aiEval.hasNonNull("mae") ? aiEval.get("mae").decimalValue() : null;
            detailNote = aiEval.path("basisNote").asText("");
        }

        Map<String, Object> basis = new LinkedHashMap<>();
        basis.put("cutoffMonth", cutoff.toString());
        basis.put("holdoutMonth", isBlank(cmd.holdoutMonth()) ? null : cmd.holdoutMonth().trim());
        basis.put("observedStartDate", scope.path("observedStartDate").asText(""));
        basis.put("observedEndDate", scope.path("observedEndDate").asText(""));
        basis.put("pairCount", pairCount);
        basis.put("note", detailNote);

        ForecastMapper.NewEvaluationRow evalRow = new ForecastMapper.NewEvaluationRow(
                runId,
                "HOLDOUT_MAE",
                mae,
                serializeJson(basis),
                LocalDateTime.now(CHINA_OFFSET)
        );
        forecastMapper.insertEvaluation(evalRow);
        return new ForecastEvaluationView(
                String.valueOf(evalRow.getId()),
                String.valueOf(runId),
                "HOLDOUT_MAE",
                mae,
                basis,
                OffsetDateTime.of(evalRow.getEvaluatedAt(), CHINA_OFFSET)
        );
    }

    private List<Map<String, Object>> buildObservedSeries(String groupBy,
                                                          Long standardJobId,
                                                          Long regionId,
                                                          LocalDate dateFrom,
                                                          LocalDate dateTo,
                                                          int minPeriods) {
        return switch (groupBy) {
            case "AGGREGATE" -> {
                List<ForecastMapper.MonthlyTotalRow> totals =
                        forecastMapper.queryMonthlyAggregateCounts(standardJobId, regionId, dateFrom, dateTo);
                List<Map<String, Object>> obs = totals.stream()
                        .map(t -> Map.<String, Object>of("month", t.monthKey(), "value", t.obsCount()))
                        .toList();
                if (!isContiguousAtLeast(obs, minPeriods)) {
                    throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INSUFFICIENT_FORECAST_PERIODS",
                            "有效观测月数不足 " + minPeriods + " 期或存在中间月份缺口，禁止填零伪造序列");
                }
                Map<String, Object> single = new LinkedHashMap<>();
                single.put("dimensionKey", "job:" + (standardJobId == null ? "ALL" : standardJobId) + ":reg:" + (regionId == null ? "ALL" : regionId));
                single.put("standardJobId", standardJobId == null ? null : String.valueOf(standardJobId));
                single.put("skillId", null);
                single.put("regionId", regionId == null ? null : String.valueOf(regionId));
                single.put("observations", obs);
                yield List.of(single);
            }
            case "STANDARD_JOB" -> buildGroupedSeries(
                    forecastMapper.queryMonthlyJobCounts(standardJobId, regionId, dateFrom, dateTo),
                    "STANDARD_JOB", regionId, minPeriods);
            case "SKILL" -> buildGroupedSeries(
                    forecastMapper.queryMonthlySkillCounts(standardJobId, regionId, dateFrom, dateTo),
                    "SKILL", regionId, minPeriods);
            case "REGION" -> buildGroupedSeries(
                    forecastMapper.queryMonthlyRegionCounts(standardJobId, regionId, dateFrom, dateTo),
                    "REGION", regionId, minPeriods);
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_GROUP_BY",
                    "groupBy 仅支持 AGGREGATE、STANDARD_JOB、SKILL 或 REGION");
        };
    }

    private List<Map<String, Object>> buildGroupedSeries(List<ForecastMapper.MonthlyDimCountRow> rows,
                                                           String dimKind,
                                                           Long fixedRegionId,
                                                           int minPeriods) {
        Map<Long, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        for (ForecastMapper.MonthlyDimCountRow r : rows) {
            if (r.dimId() == null) continue;
            grouped.computeIfAbsent(r.dimId(), k -> new ArrayList<>())
                    .add(Map.of("month", r.monthKey(), "value", r.obsCount()));
        }
        List<Map<String, Object>> seriesList = new ArrayList<>();
        for (Map.Entry<Long, List<Map<String, Object>>> entry : grouped.entrySet()) {
            if (isContiguousAtLeast(entry.getValue(), minPeriods)) {
                String idStr = String.valueOf(entry.getKey());
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("dimensionKey", switch (dimKind) {
                    case "SKILL" -> "skill:" + idStr + ":reg:" + (fixedRegionId == null ? "ALL" : fixedRegionId);
                    case "REGION" -> "reg:" + idStr;
                    default -> "job:" + idStr + ":reg:" + (fixedRegionId == null ? "ALL" : fixedRegionId);
                });
                item.put("standardJobId", "STANDARD_JOB".equals(dimKind) ? idStr : null);
                item.put("skillId", "SKILL".equals(dimKind) ? idStr : null);
                item.put("regionId", "REGION".equals(dimKind) ? idStr : (fixedRegionId == null ? null : String.valueOf(fixedRegionId)));
                item.put("observations", entry.getValue());
                seriesList.add(item);
            }
        }
        return seriesList;
    }

    private static LocalDate[] parsePeriodRange(String range) {
        if (isBlank(range)) {
            return new LocalDate[]{null, null};
        }
        String trimmed = range.trim();
        try {
            if (trimmed.contains("..")) {
                String[] parts = trimmed.split("\\.\\.", -1);
                if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
                    throw new IllegalArgumentException("invalid range");
                }
                YearMonth start = YearMonth.parse(parts[0].trim());
                YearMonth end = YearMonth.parse(parts[1].trim());
                return new LocalDate[]{start.atDay(1), end.atDay(1)};
            }
            YearMonth single = YearMonth.parse(trimmed);
            return new LocalDate[]{single.atDay(1), single.atDay(1)};
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_RANGE", "range 格式必须为 YYYY-MM 或 YYYY-MM..YYYY-MM");
        }
    }

    private static boolean isContiguousAtLeast(List<Map<String, Object>> obs, int minPeriods) {
        if (obs == null || obs.size() < minPeriods) {
            return false;
        }
        for (int i = 1; i < obs.size(); i++) {
            YearMonth prev = YearMonth.parse(String.valueOf(obs.get(i - 1).get("month")));
            YearMonth curr = YearMonth.parse(String.valueOf(obs.get(i).get("month")));
            if (!prev.plusMonths(1).equals(curr)) {
                return false;
            }
        }
        return true;
    }

    private int readIntConfig(String key, int fallback) {
        Optional<String> val = userConfigClient.fetchConfigValue(key);
        if (val.isPresent()) {
            try {
                return Integer.parseInt(val.get().trim());
            } catch (NumberFormatException ex) {
                throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INVALID_SYSTEM_CONFIG",
                        "系统参数 " + key + " 数值格式无效: " + val.get(), ex);
            }
        }
        return fallback;
    }

    private BigDecimal readDecimalConfig(String key, BigDecimal fallback) {
        Optional<String> val = userConfigClient.fetchConfigValue(key);
        if (val.isPresent()) {
            try {
                return new BigDecimal(val.get().trim());
            } catch (NumberFormatException ex) {
                throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INVALID_SYSTEM_CONFIG",
                        "系统参数 " + key + " 小数格式无效: " + val.get(), ex);
            }
        }
        return fallback;
    }

    static JobView toJobView(ForecastMapper.ForecastRunRow row) {
        String msg = row.failureReason();
        if (isBlank(msg)) {
            msg = "SUCCEEDED".equals(row.stateCode()) ? "需求预测任务完成" : "需求预测任务已受理";
        }
        int total = "SUCCEEDED".equals(row.stateCode()) ? 1 : 0;
        return new JobView(
                String.valueOf(row.id()),
                row.stateCode(),
                new JobView.Progress(1, total, "FAILED".equals(row.stateCode()) ? 1 : 0),
                toOffset(row.acceptedAt()),
                toOffset(row.startedAt()),
                toOffset(row.finishedAt()),
                row.failureCode(),
                msg,
                row.requestId()
        );
    }

    public static byte[] dimensionKeySha256(String dimKey) {
        return RecruitmentFieldParser.sha256(dimKey == null ? "ALL" : dimKey);
    }

    private JsonNode parseJsonNode(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseScopeMap(String json) {
        if (isBlank(json)) return Map.of();
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private String serializeJson(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "SERIALIZATION_ERROR", "JSON 序列化失败", ex);
        }
    }

    private static OffsetDateTime toOffset(LocalDateTime dt) {
        return dt == null ? null : OffsetDateTime.of(dt, CHINA_OFFSET);
    }

    private static long parseRequiredLong(String raw, String field) {
        try {
            return Long.parseLong(raw.trim());
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", field + " 格式无效");
        }
    }

    private static Long parseOptionalLong(String raw, String field) {
        return isBlank(raw) ? null : parseRequiredLong(raw, field);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    public record ForecastRunCommand(
            String modelConfigVersionId,
            String groupBy,
            String standardJobId,
            String regionId,
            LocalDate dateFrom,
            LocalDate dateTo,
            Integer horizonMonths
    ) {}

    public record ForecastEvaluationCommand(
            String cutoffMonth,
            String holdoutMonth
    ) {}

    public record ForecastResultItemView(
            String resultId,
            String standardJobId,
            String standardJobName,
            String skillId,
            String skillName,
            String regionId,
            String regionName,
            String periodStart,
            String periodEnd,
            String metricCode,
            BigDecimal metricValue,
            Integer rankNo,
            String alertCode,
            Map<String, Object> alertBasis
    ) {}

    public record ForecastResultsView(
            String runId,
            String modelConfigVersionId,
            Map<String, Object> inputScope,
            List<ForecastResultItemView> results,
            String nextCursor
    ) {}

    public record ForecastEvaluationView(
            String evaluationId,
            String runId,
            String metricCode,
            BigDecimal metricValue,
            Map<String, Object> basis,
            OffsetDateTime evaluatedAt
    ) {}
}
