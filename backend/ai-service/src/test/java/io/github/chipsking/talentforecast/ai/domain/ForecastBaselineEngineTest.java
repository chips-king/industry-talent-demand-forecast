package io.github.chipsking.talentforecast.ai.domain;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Implements: REQ-05, AC-05
class ForecastBaselineEngineTest {

    private final ForecastBaselineEngine engine = new ForecastBaselineEngine();

    @Test
    void t04ShouldForecastLinearTrendMovingAvgAndNaiveWithSurgeAndDropAlerts() {
        List<ForecastBaselineEngine.MonthObservation> series = List.of(
                new ForecastBaselineEngine.MonthObservation("2024-05", 100),
                new ForecastBaselineEngine.MonthObservation("2024-06", 120),
                new ForecastBaselineEngine.MonthObservation("2024-07", 140),
                new ForecastBaselineEngine.MonthObservation("2024-08", 160),
                new ForecastBaselineEngine.MonthObservation("2024-09", 180)
        );

        var linear = engine.forecastSeries("LINEAR_TREND", series, 2, 3, new BigDecimal("0.20"));
        assertThat(linear).hasSize(2);
        assertThat(linear.get(0).month()).isEqualTo("2024-10");
        assertThat(linear.get(0).predictedValue()).isEqualByComparingTo("200.00");
        assertThat(linear.get(1).month()).isEqualTo("2024-11");
        assertThat(linear.get(1).predictedValue()).isEqualByComparingTo("220.00");
        // (220 - 180) / 180 = 0.2222 > 0.20 -> SURGE
        assertThat(linear.get(1).alertCode()).isEqualTo("SURGE");

        // Sharp drop triggers DROP alert
        List<ForecastBaselineEngine.MonthObservation> dropping = List.of(
                new ForecastBaselineEngine.MonthObservation("2024-06", 200),
                new ForecastBaselineEngine.MonthObservation("2024-07", 150),
                new ForecastBaselineEngine.MonthObservation("2024-08", 100)
        );
        var dropRes = engine.forecastSeries("LINEAR_TREND", dropping, 1, 3, new BigDecimal("0.20"));
        assertThat(dropRes.get(0).predictedValue()).isEqualByComparingTo("50.00");
        assertThat(dropRes.get(0).alertCode()).isEqualTo("DROP");

        var ma3 = engine.forecastSeries("MOVING_AVG_3", series, 1, 3, new BigDecimal("0.20"));
        assertThat(ma3.get(0).predictedValue()).isEqualByComparingTo("160.00");

        var naive = engine.forecastSeries("NAIVE", series, 1, 3, new BigDecimal("0.20"));
        assertThat(naive.get(0).predictedValue()).isEqualByComparingTo("180.00");
        assertThat(naive.get(0).alertCode()).isNull();
    }

    @Test
    void t04ShouldFailFastWith422WhenPeriodsBelowMinOrHavingCalendarGaps() {
        List<ForecastBaselineEngine.MonthObservation> tooShort = List.of(
                new ForecastBaselineEngine.MonthObservation("2024-07", 100),
                new ForecastBaselineEngine.MonthObservation("2024-08", 110)
        );
        assertThatThrownBy(() -> engine.forecastSeries("LINEAR_TREND", tooShort, 1, 3, new BigDecimal("0.20")))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        // Gap between 2024-06 and 2024-08 (missing 2024-07) -> 422 (T04-05)
        List<ForecastBaselineEngine.MonthObservation> gapped = List.of(
                new ForecastBaselineEngine.MonthObservation("2024-05", 100),
                new ForecastBaselineEngine.MonthObservation("2024-06", 120),
                new ForecastBaselineEngine.MonthObservation("2024-08", 140)
        );
        assertThatThrownBy(() -> engine.forecastSeries("LINEAR_TREND", gapped, 1, 3, new BigDecimal("0.20")))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void t04ShouldComputeHoldoutMaeWithoutLeakageAndLeaveNullWhenNoPairs() {
        List<ForecastBaselineEngine.MonthObservation> trainMayToAug = List.of(
                new ForecastBaselineEngine.MonthObservation("2024-05", 100),
                new ForecastBaselineEngine.MonthObservation("2024-06", 120),
                new ForecastBaselineEngine.MonthObservation("2024-07", 140),
                new ForecastBaselineEngine.MonthObservation("2024-08", 160)
        );
        // True value in 2024-09 = 175 -> LINEAR_TREND predicts 180 -> MAE = 5.00
        List<ForecastBaselineEngine.MonthObservation> holdoutSept = List.of(
                new ForecastBaselineEngine.MonthObservation("2024-09", 175)
        );
        var evalOk = engine.evaluateHoldout("LINEAR_TREND", "dim-all", trainMayToAug, holdoutSept, 3);
        assertThat(evalOk.pairCount()).isEqualTo(1);
        assertThat(evalOk.mae()).isEqualByComparingTo("5.000000");

        // No holdout pairs -> MAE null with basis reason (T04-05)
        var evalEmpty = engine.evaluateHoldout("LINEAR_TREND", "dim-all", trainMayToAug, List.of(), 3);
        assertThat(evalEmpty.pairCount()).isZero();
        assertThat(evalEmpty.mae()).isNull();
    }
}
