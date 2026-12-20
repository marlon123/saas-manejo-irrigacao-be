package com.irrigation.application.service;

import com.irrigation.application.waterbalance.PresentationRounding;
import com.irrigation.application.waterbalance.PresentationRounding.OperatingTimeView;
import com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import com.irrigation.domain.waterbalance.PivotConfiguration;
import com.irrigation.domain.waterbalance.PivotDepthTable;
import com.irrigation.domain.waterbalance.PivotTimingCalculator;
import com.irrigation.domain.waterbalance.WaterBalanceArbitraries;
import com.irrigation.domain.waterbalance.WaterBalanceCalculator;
import com.irrigation.domain.waterbalance.WaterBalanceInputs;
import com.irrigation.domain.waterbalance.WaterBalanceResult;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Assume;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import java.math.BigDecimal;
import java.math.RoundingMode;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Propriedades 7 a 10 da política de tempo de funcionamento por sistema do plano.
 * Chama {@code WaterBalanceService.applyOperatingTime} direto, sem Spring nem repositórios.
 */
class PivotOperatingTimePolicyPropertyTest {

    private static final WaterBalanceCalculator CALCULATOR = new WaterBalanceCalculator();
    private static final PivotTimingCalculator PIVOT = new PivotTimingCalculator(PivotDepthTable.standard());

    @Provide
    Arbitrary<WaterBalanceInputs> anyInputs() {
        return Arbitraries.of(true, false).flatMap(WaterBalanceArbitraries::inputs);
    }

    @Provide
    Arbitrary<ManagementPlanIrrigationSystem> systems() {
        return Arbitraries.of(ManagementPlanIrrigationSystem.values());
    }

    private static WaterBalanceInputs withRate(WaterBalanceInputs in, BigDecimal rate) {
        return new WaterBalanceInputs(in.etp(), in.precipitation(), in.manualIrrigation(),
                in.fieldCapacity(), in.permanentWiltingPoint(), in.bulkDensity(), in.rootDepth(),
                in.kc(), in.availabilityFactor(), new SprinklerRate(rate), in.firstDayOfFirstPlan(),
                in.previousAfdFinal(), in.previousDayAppliedDepth(), in.cycleContext());
    }

    // Feature: center-pivot-irrigation-timing, Property 7: Escopo pelo sistema do plano e tempo de funcionamento
    // **Validates: Requirements 4.1, 4.2, 4.3, 5.1, 5.2, 5.3**
    @Property(tries = 200)
    void property7_scopeBySystemAndOperatingTime(
            @ForAll("anyInputs") WaterBalanceInputs in,
            @ForAll("systems") ManagementPlanIrrigationSystem system) {
        WaterBalanceResult base = CALCULATOR.calculate(in);
        WaterBalanceResult out = WaterBalanceService.applyOperatingTime(system, base, PIVOT);

        assertThat(out.irrigationSystem()).isEqualTo(system);
        if (system == ManagementPlanIrrigationSystem.CENTER_PIVOT && base.recommended()) {
            assertThat(out.pivotTiming()).isNotNull();
            assertThat(out.pivotTiming()).isEqualTo(PIVOT.select(base.waterDeficit()));
            assertThat(out.operatingTimeHours()).isEqualByComparingTo(out.pivotTiming().lapTimeHours());
            if (out.pivotTiming().status().name().equals("REIRRIGATION_REQUIRED")) {
                assertThat(out.operatingTimeHours()).isEqualByComparingTo("74.40");
            }
        } else if (system == ManagementPlanIrrigationSystem.CENTER_PIVOT) {
            assertThat(out.pivotTiming()).isNull();
            assertThat(out.operatingTimeHours().signum()).isZero();
        } else {
            assertThat(out.pivotTiming()).isNull();
            assertThat(out.operatingTimeHours()).isEqualByComparingTo(base.operatingTimeHours());
            if (!base.recommended()) {
                assertThat(out.operatingTimeHours().signum()).isZero();
            }
        }
    }

    // Feature: center-pivot-irrigation-timing, Property 8: Preservação das fórmulas do balanço
    // **Validates: Requirements 4.5, 4.6, 4.8**
    @Property(tries = 200)
    void property8_balanceFormulasPreserved(
            @ForAll("anyInputs") WaterBalanceInputs in,
            @ForAll("systems") ManagementPlanIrrigationSystem system) {
        WaterBalanceResult base = CALCULATOR.calculate(in);
        WaterBalanceResult out = WaterBalanceService.applyOperatingTime(system, base, PIVOT);

        assertThat(out.etc()).isEqualTo(base.etc());
        assertThat(out.cad()).isEqualTo(base.cad());
        assertThat(out.afdInitial()).isEqualTo(base.afdInitial());
        assertThat(out.afdFinal()).isEqualTo(base.afdFinal());
        assertThat(out.waterDeficit()).isEqualTo(base.waterDeficit());
        assertThat(out.recommended()).isEqualTo(base.recommended());
        assertThat(out.noRecommendationReason()).isEqualTo(base.noRecommendationReason());
        assertThat(out.appliedDepth()).isEqualTo(base.appliedDepth());
        if (out.recommended()) {
            BigDecimal im = in.manualIrrigation().value();
            assertThat(out.appliedDepth()).isEqualByComparingTo(im.add(out.waterDeficit()));
        }
    }

    // Feature: center-pivot-irrigation-timing, Property 9: Independência da taxa do aspersor em plano de pivô
    // **Validates: Requirements 5.4**
    @Property(tries = 200)
    void property9_sprinklerRateIndependenceInPivotPlan(
            @ForAll("anyInputs") WaterBalanceInputs in,
            @ForAll("rate") BigDecimal rateA,
            @ForAll("rate") BigDecimal rateB) {
        Assume.that(rateA.compareTo(rateB) != 0);
        WaterBalanceResult a = WaterBalanceService.applyOperatingTime(
                ManagementPlanIrrigationSystem.CENTER_PIVOT,
                CALCULATOR.calculate(withRate(in, rateA)), PIVOT);
        WaterBalanceResult b = WaterBalanceService.applyOperatingTime(
                ManagementPlanIrrigationSystem.CENTER_PIVOT,
                CALCULATOR.calculate(withRate(in, rateB)), PIVOT);

        assertThat(a.pivotTiming()).isEqualTo(b.pivotTiming());
        assertThat(a.operatingTimeHours()).isEqualByComparingTo(b.operatingTimeHours());
    }

    @Provide
    Arbitrary<BigDecimal> rate() {
        return WaterBalanceArbitraries.sprinklerRate();
    }

    // Feature: center-pivot-irrigation-timing, Property 10: Distribuição do tempo em horas inteiras e minutos
    // **Validates: Requirements 5.5**
    @Property(tries = 200)
    void property10_wholeHoursAndMinutesDistribution(
            @ForAll("tableLap") BigDecimal tableLap,
            @ForAll("recommendedDeficit") BigDecimal deficit) {
        assertDistribution(tableLap.setScale(10));

        WaterBalanceResult base = new WaterBalanceResult(BigDecimal.ONE, BigDecimal.TEN, BigDecimal.TEN,
                BigDecimal.ZERO, deficit, deficit, true, null, BigDecimal.ZERO);
        WaterBalanceResult out = WaterBalanceService.applyOperatingTime(
                ManagementPlanIrrigationSystem.CENTER_PIVOT, base, PIVOT);
        assertThat(out.pivotTiming()).isNotNull();
        assertDistribution(out.operatingTimeHours());
    }

    @Provide
    Arbitrary<BigDecimal> recommendedDeficit() {
        return Arbitraries.bigDecimals().between(new BigDecimal("0.1"), new BigDecimal("120")).ofScale(3);
    }
    @Provide
    Arbitrary<BigDecimal> tableLap() {
        return Arbitraries.of(PivotDepthTable.standard().rows().toArray(new PivotConfiguration[0]))
                .map(PivotConfiguration::lapTimeHours);
    }

    private static void assertDistribution(BigDecimal hours) {
        OperatingTimeView view = PresentationRounding.operatingTime(hours);
        BigDecimal expected = hours.multiply(BigDecimal.valueOf(60)).setScale(0, RoundingMode.HALF_UP);
        assertThat(view.minutes()).isBetween(0, 59);
        assertThat(BigDecimal.valueOf(view.wholeHours() * 60L + view.minutes())).isEqualByComparingTo(expected);
    }
}
