package io.github.chipsking.talentforecast.ai.domain;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// Implements: REQ-05, AC-05
@Component
public class ForecastBaselineEngine {

    private static final String ALERT_RULE_VERSION = "1.0.0";

    public List<ForecastPoint> forecastSeries(String modelKey,
                                              List<MonthObservation> observations,
                                              int horizonMonths,
                                              int minPeriods,
                                              BigDecimal momAlertThreshold) {
        String model = normalizeModelKey(modelKey);
        int safeHorizon = Math.max(1, Math.min(horizonMonths, 12));
        int safeMinPeriods = Math.max(1, minPeriods);
        BigDecimal threshold = momAlertThreshold == null ? new BigDecimal("0.20") : momAlertThreshold;

        List<ParsedObservation> sorted = validateAndSort(observations, safeMinPeriods);
        int n = sorted.size();
        ParsedObservation lastObs = sorted.get(n - 1);
        double[] values = sorted.stream().mapToDouble(ParsedObservation::value).toArray();

        List<ForecastPoint> points = new ArrayList<>();
        for (int step = 1; step <= safeHorizon; step++) {
            YearMonth targetMonth = lastObs.month().plusMonths(step);
            double rawPred = predictStep(model, values, step, points);
            BigDecimal pred = BigDecimal.valueOf(Math.max(0.0, rawPred)).setScale(2, RoundingMode.HALF_UP);
            AlertEvaluation alert = evaluateAlert(lastObs.month().toString(), lastObs.value(), pred, threshold);
            points.add(new ForecastPoint(
                    targetMonth.toString(),
                    targetMonth.atDay(1).toString(),
                    targetMonth.atEndOfMonth().toString(),
                    pred,
                    alert.alertCode(),
                    alert.basis()
            ));
        }
        return points;
    }

    public HoldoutEvaluation evaluateHoldout(String modelKey,
                                             String dimensionKey,
                                             List<MonthObservation> trainObservations,
                                             List<MonthObservation> holdoutActuals,
                                             int minPeriods) {
        String model = normalizeModelKey(modelKey);
        int safeMinPeriods = Math.max(1, minPeriods);
        List<ParsedObservation> train = validateAndSort(trainObservations, safeMinPeriods);

        if (holdoutActuals == null || holdoutActuals.isEmpty()) {
            return new HoldoutEvaluation(dimensionKey, 0, null, "留出期无有效实测观测，无法配对计算 MAE");
        }

        YearMonth trainLastMonth = train.get(train.size() - 1).month();
        Map<YearMonth, Double> actualByMonth = new LinkedHashMap<>();
        YearMonth maxHoldoutMonth = trainLastMonth;
        for (MonthObservation obs : holdoutActuals) {
            YearMonth ym = parseMonth(obs.month());
            if (!ym.isAfter(trainLastMonth)) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "HOLDOUT_LEAKAGE_DETECTED",
                        "留出观测期必须严格晚于训练截止月: " + ym);
            }
            actualByMonth.put(ym, obs.value());
            if (ym.isAfter(maxHoldoutMonth)) {
                maxHoldoutMonth = ym;
            }
        }

        int horizon = (int) (trainLastMonth.until(maxHoldoutMonth, java.time.temporal.ChronoUnit.MONTHS));
        List<ForecastPoint> preds = forecastSeries(model, trainObservations, Math.max(1, horizon), safeMinPeriods, new BigDecimal("0.20"));

        BigDecimal absErrorSum = BigDecimal.ZERO;
        int pairs = 0;
        for (ForecastPoint p : preds) {
            YearMonth pm = YearMonth.parse(p.month());
            Double actual = actualByMonth.get(pm);
            if (actual != null) {
                BigDecimal err = p.predictedValue().subtract(BigDecimal.valueOf(actual)).abs();
                absErrorSum = absErrorSum.add(err);
                pairs++;
            }
        }

        if (pairs == 0) {
            return new HoldoutEvaluation(dimensionKey, 0, null, "预测期与留出实测未形成有效配对");
        }
        BigDecimal mae = absErrorSum.divide(BigDecimal.valueOf(pairs), 6, RoundingMode.HALF_UP);
        return new HoldoutEvaluation(dimensionKey, pairs, mae,
                "model=" + model + ";trainPeriods=" + train.size() + ";pairedCount=" + pairs);
    }

    private static List<ParsedObservation> validateAndSort(List<MonthObservation> observations, int minPeriods) {
        if (observations == null || observations.size() < minPeriods) {
            int actual = observations == null ? 0 : observations.size();
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INSUFFICIENT_FORECAST_PERIODS",
                    "有效观测月数不足，至少需要 " + minPeriods + " 个连续有效观测月（实际仅 " + actual + " 个）");
        }
        List<ParsedObservation> parsed = observations.stream()
                .map(o -> new ParsedObservation(parseMonth(o.month()), o.value()))
                .sorted(Comparator.comparing(ParsedObservation::month))
                .toList();

        for (int i = 1; i < parsed.size(); i++) {
            YearMonth prev = parsed.get(i - 1).month();
            YearMonth curr = parsed.get(i).month();
            if (prev.equals(curr)) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "DUPLICATE_OBSERVATION_MONTH",
                        "观测序列存在重复月份: " + curr);
            }
            if (!prev.plusMonths(1).equals(curr)) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INSUFFICIENT_FORECAST_PERIODS",
                        "有效观测月存在时间缺口（" + prev + " 至 " + curr + "），禁止用零值填补缺失观测");
            }
        }
        return parsed;
    }

    private static double predictStep(String model, double[] values, int step, List<ForecastPoint> priorPreds) {
        int n = values.length;
        return switch (model) {
            case "LINEAR_TREND" -> {
                double sumT = 0;
                double sumY = 0;
                for (int i = 0; i < n; i++) {
                    sumT += i;
                    sumY += values[i];
                }
                double meanT = sumT / n;
                double meanY = sumY / n;
                double num = 0;
                double den = 0;
                for (int i = 0; i < n; i++) {
                    double dt = i - meanT;
                    num += dt * (values[i] - meanY);
                    den += dt * dt;
                }
                double slope = den == 0 ? 0.0 : num / den;
                double intercept = meanY - slope * meanT;
                yield intercept + slope * (n - 1 + step);
            }
            case "MOVING_AVG_3" -> {
                List<Double> window = new ArrayList<>();
                for (double v : values) {
                    window.add(v);
                }
                for (ForecastPoint p : priorPreds) {
                    window.add(p.predictedValue().doubleValue());
                }
                int start = Math.max(0, window.size() - 3);
                double sum = 0;
                for (int i = start; i < window.size(); i++) {
                    sum += window.get(i);
                }
                yield sum / (window.size() - start);
            }
            case "NAIVE" -> values[n - 1];
            default -> throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "UNSUPPORTED_FORECAST_MODEL",
                    "不支持的预测基线模型: " + model);
        };
    }

    private static AlertEvaluation evaluateAlert(String lastMonth, double lastVal, BigDecimal pred, BigDecimal threshold) {
        BigDecimal lastDec = BigDecimal.valueOf(lastVal).setScale(2, RoundingMode.HALF_UP);
        Map<String, Object> basis = new LinkedHashMap<>();
        basis.put("ruleVersion", ALERT_RULE_VERSION);
        basis.put("threshold", threshold);
        basis.put("lastObservedMonth", lastMonth);
        basis.put("lastObservedValue", lastDec);
        basis.put("predictedValue", pred);

        if (lastVal <= 0.0) {
            if (pred.compareTo(BigDecimal.ZERO) > 0) {
                basis.put("changeRate", null);
                basis.put("note", "上个有效观测月实测值为 0 且本期预测大于 0");
                return new AlertEvaluation("SURGE", basis);
            }
            basis.put("changeRate", BigDecimal.ZERO);
            return new AlertEvaluation(null, basis);
        }

        BigDecimal rate = pred.subtract(lastDec).divide(lastDec, 4, RoundingMode.HALF_UP);
        basis.put("changeRate", rate);
        if (rate.compareTo(threshold) > 0) {
            return new AlertEvaluation("SURGE", basis);
        }
        if (rate.compareTo(threshold.negate()) < 0) {
            return new AlertEvaluation("DROP", basis);
        }
        return new AlertEvaluation(null, basis);
    }

    private static String normalizeModelKey(String modelKey) {
        if (modelKey == null || modelKey.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MISSING_FORECAST_MODEL", "预测模型标识不能为空");
        }
        return modelKey.trim().toUpperCase(Locale.ROOT);
    }

    private static YearMonth parseMonth(String raw) {
        try {
            return YearMonth.parse(raw.trim());
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MONTH_FORMAT", "月份格式须为 YYYY-MM: " + raw);
        }
    }

    private record ParsedObservation(YearMonth month, double value) {}
    private record AlertEvaluation(String alertCode, Map<String, Object> basis) {}

    public record MonthObservation(String month, double value) {}
    public record ForecastPoint(String month, String periodStart, String periodEnd,
                                BigDecimal predictedValue, String alertCode, Map<String, Object> alertBasis) {}
    public record HoldoutEvaluation(String dimensionKey, int pairCount, BigDecimal mae, String basisNote) {}
}
