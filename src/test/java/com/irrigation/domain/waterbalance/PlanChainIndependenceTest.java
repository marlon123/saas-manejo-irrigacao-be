package com.irrigation.domain.waterbalance;

import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.BulkDensity;
import com.irrigation.domain.model.valueobjects.CycleDay;
import com.irrigation.domain.model.valueobjects.EtpDepth;
import com.irrigation.domain.model.valueobjects.GravimetricWaterContent;
import com.irrigation.domain.model.valueobjects.Kc;
import com.irrigation.domain.model.valueobjects.ManualIrrigationDepth;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.domain.model.valueobjects.PrecipitationDepth;
import com.irrigation.domain.model.valueobjects.RootDepth;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Cadeia independente por plano (metodologia 5.0): o primeiro dia de qualquer plano parte de
 * AFDi = CAD × F e não usa a AFDf de nenhum balanço anterior.
 *
 * <p>Base: CC = 30, PMP = 15, D = 1,3, Z = 500 → CAD = 97,5; F = 0,5 → AFDi do primeiro dia = 48,75.
 */
class PlanChainIndependenceTest {

    private final WaterBalanceCalculator calculator = new WaterBalanceCalculator();

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    private static WaterBalanceInputs inputs(boolean firstDayOfPlan, BigDecimal previousAfdFinal,
                                             int cycleDay, int tr, String etp) {
        return new WaterBalanceInputs(
                new EtpDepth(bd(etp)), new PrecipitationDepth(bd("0")), new ManualIrrigationDepth(bd("0")),
                new GravimetricWaterContent(bd("30")), new GravimetricWaterContent(bd("15")),
                new BulkDensity(bd("1.3")), new RootDepth(bd("500")), new Kc(bd("1")),
                new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("5")),
                firstDayOfPlan, previousAfdFinal, BigDecimal.ZERO,
                new CycleContext(new CycleDay(cycleDay), new MinIrrigationInterval(tr)));
    }

    @Test
    @DisplayName("A versão vigente da metodologia é 5.0")
    void methodologyVersionIs5() {
        assertThat(WaterBalanceCalculator.METHODOLOGY_VERSION).isEqualTo("5.0");
    }

    @Test
    @DisplayName("Primeiro dia de plano: AFDi = CAD × F e DH = AFDi − AFDf, qualquer que seja o TR")
    void firstDayOfPlanStartsFromCadTimesF() {
        for (int tr : new int[] {1, 5, 10}) {
            WaterBalanceResult r = calculator.calculate(inputs(true, null, 1, tr, "4"));
            assertThat(r.afdInitial().compareTo(bd("48.75"))).as("TR " + tr).isZero();
            assertThat(r.afdFinal().compareTo(bd("44.75"))).as("TR " + tr).isZero();
            assertThat(r.waterDeficit().compareTo(bd("4"))).as("TR " + tr).isZero();
        }
    }

    @Test
    @DisplayName("Primeiro dia de plano posterior calcula igual ao primeiro dia do primeiro plano")
    void laterPlanFirstDayEqualsFirstPlanFirstDay() {
        WaterBalanceResult a = calculator.calculate(inputs(true, null, 1, 3, "7"));
        WaterBalanceResult b = calculator.calculate(inputs(true, null, 1, 3, "7"));
        assertThat(b).isEqualTo(a);
        assertThat(b.afdInitial().compareTo(bd("48.75"))).isZero();
    }

    @Test
    @DisplayName("Primeiro dia de plano não aceita AFDf anterior: nenhum vínculo com o plano anterior")
    void firstDayOfPlanRejectsPreviousAfdFinal() {
        assertThatThrownBy(() -> inputs(true, bd("10"), 1, 1, "4"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("primeiro dia do plano");
    }

    @Test
    @DisplayName("Dias seguintes do plano exigem a AFDf anterior")
    void laterDaysRequirePreviousAfdFinal() {
        assertThatThrownBy(() -> inputs(false, null, 2, 1, "4"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Primeiro dia de plano exige cycleDay = 1")
    void firstDayOfPlanRequiresCycleDayOne() {
        assertThatThrownBy(() -> inputs(true, null, 2, 1, "4"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cycleDay = 1");
    }
}
