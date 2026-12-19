package com.irrigation.domain.waterbalance;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.math.RoundingMode;

import static org.assertj.core.api.Assertions.assertThat;

/** Testes de exemplo do {@link PivotTimingCalculator} (Req 2.2-2.4, 3.4, 3.5). */
class PivotTimingCalculatorTest {

    private final PivotTimingCalculator calculator =
            new PivotTimingCalculator(PivotDepthTable.standard());

    @ParameterizedTest(name = "DH = lâmina da linha {0}")
    @CsvSource({
            "0,100,2.2,7.44", "1,95,2.3,7.83", "2,90,2.4,8.27", "3,85,2.6,8.75", "4,80,2.8,9.30",
            "5,75,2.9,9.92", "6,70,3.1,10.63", "7,65,3.4,11.45", "8,60,3.7,12.40", "9,55,4.0,13.53",
            "10,50,4.4,14.88", "11,45,4.9,16.53", "12,40,5.5,18.60", "13,35,6.3,21.26",
            "14,30,7.3,24.80", "15,25,8.8,29.76", "16,20,11.0,37.20", "17,15,14.7,49.60",
            "18,10,22.0,74.40"})
    void depthEqualToRowSelectsThatRow(int index, int speed, String depth, String lap) {
        PivotTimingResult result = calculator.select(new BigDecimal(depth));

        assertThat(result.status()).isEqualTo(PivotTimingStatus.CONFIGURATION_FOUND);
        assertThat(result.configuration()).isEqualTo(PivotDepthTable.standard().rows().get(index));
        assertThat(result.speedPercent()).isEqualTo(speed);
        assertThat(result.depthMm().compareTo(new BigDecimal(depth))).isZero();
        assertThat(result.lapTimeHours().compareTo(new BigDecimal(lap))).isZero();
    }

    @ParameterizedTest(name = "DH {0} -> {1}%")
    @CsvSource({
            "2.2499,100", "2.25,95", "2.2501,95",
            "0.0001,100", "2.0,100", "2.2,100",
            "22.0,10", "22.04,10"})
    void boundariesAndSmallValuesFindConfiguration(String dh, int speed) {
        PivotTimingResult result = calculator.select(new BigDecimal(dh));

        assertThat(result.status()).isEqualTo(PivotTimingStatus.CONFIGURATION_FOUND);
        assertThat(result.speedPercent()).isEqualTo(speed);
    }

    @Test
    void dhRoundingToZeroStillSelectsFirstRow() {
        BigDecimal dh = new BigDecimal("0.0001");
        assertThat(dh.setScale(1, RoundingMode.HALF_UP).signum()).isZero();

        PivotTimingResult result = calculator.select(dh);

        assertThat(result.status()).isEqualTo(PivotTimingStatus.CONFIGURATION_FOUND);
        assertThat(result.speedPercent()).isEqualTo(100);
        assertThat(result.depthMm()).isEqualTo(new BigDecimal("2.2"));
        assertThat(result.lapTimeHours()).isEqualTo(new BigDecimal("7.44"));
    }

    @ParameterizedTest(name = "DH {0} exige reirrigação")
    @CsvSource({"22.05", "22.5", "100.0"})
    void dhAboveMaxRequiresReirrigationWithMaxConfiguration(String dh) {
        PivotTimingResult result = calculator.select(new BigDecimal(dh));

        assertThat(result.status()).isEqualTo(PivotTimingStatus.REIRRIGATION_REQUIRED);
        assertThat(result.configuration()).isEqualTo(PivotDepthTable.standard().max());
        assertThat(result.speedPercent()).isEqualTo(10);
        assertThat(result.depthMm()).isEqualTo(new BigDecimal("22.0"));
        assertThat(result.lapTimeHours()).isEqualTo(new BigDecimal("74.40"));
    }

    @Test
    void roundsInSingleStepNotTwo() {
        BigDecimal dh = new BigDecimal("2.2499");
        // Duas etapas (3 casas e depois 1 casa) dariam 2,25 e então 2,3, que cairia na linha 2.
        BigDecimal twoSteps = dh.setScale(2, RoundingMode.HALF_UP).setScale(1, RoundingMode.HALF_UP);
        assertThat(twoSteps).isEqualTo(new BigDecimal("2.3"));

        PivotTimingResult result = calculator.select(dh);

        assertThat(result.speedPercent()).isEqualTo(100);
        assertThat(result.depthMm()).isEqualTo(new BigDecimal("2.2"));
    }
}
