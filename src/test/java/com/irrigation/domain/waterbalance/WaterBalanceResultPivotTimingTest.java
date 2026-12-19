package com.irrigation.domain.waterbalance;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Testes de exemplo do campo {@code pivotTiming} de {@link WaterBalanceResult} (Req 5.1, 5.2, 9.2, 9.3). */
class WaterBalanceResultPivotTimingTest {

    private static final PivotTimingResult TIMING =
            new PivotTimingCalculator(PivotDepthTable.standard()).select(new BigDecimal("3.0"));

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    private static WaterBalanceResult recommended() {
        return new WaterBalanceResult(bd("5"), bd("50"), bd("40"), bd("35"), bd("3.0"),
                bd("3.0"), true, null, bd("0"));
    }

    @Test
    void nineArgumentConstructorHasNullPivotTiming() {
        assertThat(recommended().pivotTiming()).isNull();
    }

    @Test
    void withPivotTimingSetsOperatingTimeToLapTimeWithScaleTen() {
        WaterBalanceResult result = recommended().withPivotTiming(TIMING);

        assertThat(result.pivotTiming()).isEqualTo(TIMING);
        assertThat(result.operatingTimeHours().compareTo(TIMING.lapTimeHours())).isZero();
        assertThat(result.operatingTimeHours().scale()).isEqualTo(10);
        assertThat(result.appliedDepth()).isEqualTo(recommended().appliedDepth());
    }

    @Test
    void withAppliedDepthPreservesPivotTiming() {
        WaterBalanceResult result = recommended().withPivotTiming(TIMING).withAppliedDepth(bd("4.5"));

        assertThat(result.appliedDepth()).isEqualTo(bd("4.5"));
        assertThat(result.pivotTiming()).isEqualTo(TIMING);
        assertThat(result.operatingTimeHours().compareTo(TIMING.lapTimeHours())).isZero();
    }

    @Test
    void constructorRejectsPivotTimingWithoutRecommendation() {
        assertThatThrownBy(() -> new WaterBalanceResult(bd("5"), bd("50"), bd("40"), bd("35"),
                bd("3.0"), bd("0"), false, NoRecommendationReason.MIN_IRRIGATION_INTERVAL_NOT_REACHED,
                TIMING.lapTimeHours(), TIMING))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void constructorRejectsOperatingTimeDifferentFromLapTime() {
        assertThatThrownBy(() -> new WaterBalanceResult(bd("5"), bd("50"), bd("40"), bd("35"),
                bd("3.0"), bd("3.0"), true, null, bd("1.0"), TIMING))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void constructorAcceptsOperatingTimeEqualToLapTimeWithDifferentScale() {
        WaterBalanceResult result = new WaterBalanceResult(bd("5"), bd("50"), bd("40"), bd("35"),
                bd("3.0"), bd("3.0"), true, null, bd("10.6300000000"), TIMING);

        assertThat(result.pivotTiming()).isEqualTo(TIMING);
    }
}
