package io.github.chipsking.talentforecast.data.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.data.domain.ApiException;
import io.github.chipsking.talentforecast.data.domain.TransientIngestionException;
import io.github.chipsking.talentforecast.data.infrastructure.http.AiServiceClient;
import io.github.chipsking.talentforecast.data.infrastructure.mq.CrossServiceAuditPublisher;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.ForecastMapper;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// Implements: REQ-05, AC-05, D-05
@Component
public class ForecastWorker {

    private static final ZoneOffset CHINA_OFFSET = ZoneOffset.ofHours(8);

    private final ForecastMapper forecastMapper;
    private final AiServiceClient aiServiceClient;
    private final CrossServiceAuditPublisher auditPublisher;
    private final ObjectMapper objectMapper;

    public ForecastWorker(ForecastMapper forecastMapper,
                          AiServiceClient aiServiceClient,
                          CrossServiceAuditPublisher auditPublisher,
                          ObjectMapper objectMapper) {
        this.forecastMapper = forecastMapper;
        this.aiServiceClient = aiServiceClient;
        this.auditPublisher = auditPublisher;
        this.objectMapper = objectMapper;
    }

    public void executeRun(long runId, String requestId) {
        LocalDateTime claimedStartedAt = LocalDateTime.now(CHINA_OFFSET).truncatedTo(ChronoUnit.MILLIS);
        if (forecastMapper.claimRunForExecution(runId, claimedStartedAt) == 0) {
            return;
        }

        ForecastMapper.ForecastRunRow run = forecastMapper.findRunById(runId);
        try {
            JsonNode scope = objectMapper.readTree(run.inputScopeJson());
            int horizon = scope.path("horizonMonths").asInt(1);
            int minPeriods = scope.path("minPeriods").asInt(3);
            BigDecimal threshold = scope.has("momAlertThreshold")
                    ? scope.get("momAlertThreshold").decimalValue()
                    : new BigDecimal("0.20");
            List<Map<String, Object>> seriesList = objectMapper.convertValue(
                    scope.path("seriesList"), new TypeReference<>() {});

            JsonNode aiResult = aiServiceClient.runForecast(
                    String.valueOf(run.modelConfigVersionId()), seriesList, horizon, minPeriods, threshold);

            List<PendingResult> rows = new ArrayList<>();
            for (JsonNode s : aiResult.path("series")) {
                String dimKey = s.path("dimensionKey").asText("ALL");
                Long stdJobId = parseNullableLong(s.path("standardJobId"));
                Long skillId = parseNullableLong(s.path("skillId"));
                Long regionId = parseNullableLong(s.path("regionId"));

                for (JsonNode pt : s.path("points")) {
                    LocalDate start = LocalDate.parse(pt.path("periodStart").asText());
                    LocalDate end = LocalDate.parse(pt.path("periodEnd").asText());
                    BigDecimal val = pt.path("predictedValue").decimalValue();
                    String alertCode = pt.hasNonNull("alertCode") ? pt.get("alertCode").asText() : null;
                    String alertBasis = pt.has("alertBasis") ? objectMapper.writeValueAsString(pt.get("alertBasis")) : null;
                    rows.add(new PendingResult(dimKey, stdJobId, skillId, regionId, start, end, val, alertCode, alertBasis));
                }
            }

            // Rank within each forecast target period descending by predicted value
            Map<LocalDate, List<PendingResult>> byPeriod = new LinkedHashMap<>();
            for (PendingResult r : rows) {
                byPeriod.computeIfAbsent(r.periodStart(), k -> new ArrayList<>()).add(r);
            }
            for (List<PendingResult> group : byPeriod.values()) {
                group.sort(Comparator.comparing(PendingResult::metricValue).reversed().thenComparing(PendingResult::dimKey));
                for (int i = 0; i < group.size(); i++) {
                    PendingResult r = group.get(i);
                    forecastMapper.upsertForecastResult(new ForecastMapper.NewForecastResultRow(
                            runId,
                            r.standardJobId(),
                            r.skillId(),
                            r.regionId(),
                            ForecastService.dimensionKeySha256(r.dimKey()),
                            r.periodStart(),
                            r.periodEnd(),
                            "POSTING_COUNT",
                            r.metricValue(),
                            i + 1,
                            r.alertCode(),
                            r.alertBasisJson()
                    ));
                }
            }

            forecastMapper.completeRunSucceeded(runId, claimedStartedAt, LocalDateTime.now(CHINA_OFFSET));
            auditPublisher.publish(null, "FORECAST_RUN_SUCCEEDED", "forecastRun:" + runId, "SUCCESS",
                    "results=" + rows.size() + ", requestId=" + requestId, false);
        } catch (TransientIngestionException ex) {
            forecastMapper.rollbackRunToQueued(runId, claimedStartedAt);
            throw ex;
        } catch (ApiException ex) {
            if (ex.getStatus().value() == 503 || ex.getStatus().value() == 504) {
                forecastMapper.rollbackRunToQueued(runId, claimedStartedAt);
                throw new TransientIngestionException("AI 预测依赖暂不可用", ex);
            }
            forecastMapper.completeRunFailed(runId, claimedStartedAt, ex.getErrorCode(), ex.getMessage(),
                    LocalDateTime.now(CHINA_OFFSET));
        } catch (Exception ex) {
            String msg = ex.getMessage() == null ? "预测任务执行失败" : ex.getMessage();
            forecastMapper.completeRunFailed(runId, claimedStartedAt, "FORECAST_FAILED",
                    msg.length() > 500 ? msg.substring(0, 500) : msg, LocalDateTime.now(CHINA_OFFSET));
        }
    }

    private static Long parseNullableLong(JsonNode n) {
        if (n == null || n.isNull() || n.asText().isBlank()) return null;
        return Long.parseLong(n.asText().trim());
    }

    private record PendingResult(String dimKey, Long standardJobId, Long skillId, Long regionId,
                                 LocalDate periodStart, LocalDate periodEnd, BigDecimal metricValue,
                                 String alertCode, String alertBasisJson) {}
}
