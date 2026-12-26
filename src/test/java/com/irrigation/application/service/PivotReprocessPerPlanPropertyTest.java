package com.irrigation.application.service;

import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.domain.model.ManagementPlan;
import com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem;
import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import com.irrigation.domain.waterbalance.PivotDepthTable;
import com.irrigation.domain.waterbalance.PivotTimingCalculator;
import com.irrigation.domain.waterbalance.WaterBalanceCalculator;
import com.irrigation.domain.waterbalance.WaterBalanceResult;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.statistics.Statistics;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.irrigation.support.TestData.bd;
import static com.irrigation.support.TestData.scenarioDate;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Propriedade 17: cada dia reprocessado usa o sistema do plano daquele dia.
 *
 * <p>Dois ou três planos sequenciais da mesma área, cada um com sistema e TR gerados, cadeia de 7 dias já
 * calculada com {@code calculate}. A meteorologia é alterada antes do {@code reprocess} para que o DH
 * recalculado difira do gravado, e o LA gravado precisa ser preservado mesmo assim.
 */
class PivotReprocessPerPlanPropertyTest {

    private static final int DAYS = 7;
    private static final WaterBalanceCalculator CALCULATOR = new WaterBalanceCalculator();
    private static final PivotTimingCalculator PIVOT = new PivotTimingCalculator(PivotDepthTable.standard());

    private static String mm(int hundredths) {
        return BigDecimal.valueOf(hundredths, 2).toPlainString();
    }

    // Feature: center-pivot-irrigation-timing, Property 17: Sistema aplicado por dia no reprocessamento
    // **Validates: Requirements 8.3, 8.4, 8.10**
    @Property(tries = 100)
    void reprocessAppliesTheSystemOfEachDaysPlan(
            @ForAll @IntRange(min = 2, max = 3) int planCount,
            @ForAll @Size(3) List<ManagementPlanIrrigationSystem> systems,
            @ForAll @Size(3) List<@IntRange(min = 1, max = 3) Integer> intervals,
            @ForAll @IntRange(min = 2, max = 4) int secondStart,
            @ForAll @IntRange(min = 1, max = 3) int gap,
            @ForAll @Size(DAYS) List<@IntRange(min = 1, max = 2000) Integer> etp,
            @ForAll @Size(DAYS) List<@IntRange(min = 0, max = 500) Integer> precipitation,
            @ForAll @Size(DAYS) List<@IntRange(min = 0, max = 500) Integer> irrigation,
            @ForAll @Size(DAYS) List<@IntRange(min = 1, max = 2000) Integer> newEtp) {

        int thirdStart = secondStart + gap;
        WaterBalanceServiceHarness h = new WaterBalanceServiceHarness();
        h.registerBase(systems.get(0));
        for (int d = 1; d <= DAYS; d++) {
            h.weather.upsert(com.irrigation.support.TestData.dailyWeather(h.areaId, scenarioDate(d),
                    mm(etp.get(d - 1)), mm(precipitation.get(d - 1))));
            h.irrigation.upsert(com.irrigation.support.TestData.manualIrrigation(h.areaId, scenarioDate(d),
                    mm(irrigation.get(d - 1))));
        }

        // plano de cada dia, montado em paralelo com o cadastro
        List<ManagementPlan> planList = new ArrayList<>();
        h.plan.updateParameters(h.plan.getAvailabilityFactor(), h.plan.getSprinklerRate(),
                new MinIrrigationInterval(intervals.get(0)), systems.get(0));
        h.plan.close(scenarioDate(secondStart - 1));
        planList.add(h.plan);
        ManagementPlan second = plan(h, secondStart, intervals.get(1), systems.get(1));
        h.plans.save(second);
        planList.add(second);
        if (planCount == 3) {
            second.close(scenarioDate(thirdStart - 1));
            ManagementPlan third = plan(h, thirdStart, intervals.get(2), systems.get(2));
            h.plans.save(third);
            planList.add(third);
        }

        h.calculateDays(DAYS);
        List<DailyWaterBalance> before = h.balances.snapshot();

        for (int d = 1; d <= DAYS; d++) {
            h.weather.upsert(com.irrigation.support.TestData.dailyWeather(h.areaId, scenarioDate(d),
                    mm(newEtp.get(d - 1)), mm(precipitation.get(d - 1))));
        }

        h.reprocessFrom(1);

        boolean pivotRecommended = false;
        boolean sprinklerRecommended = false;
        boolean notRecommended = false;
        for (int d = 1; d <= DAYS; d++) {
            LocalDate date = scenarioDate(d);
            ManagementPlanIrrigationSystem system = planList.stream()
                    .filter(p -> !p.getStartDate().isAfter(date)
                            && (p.getEndDate() == null || !p.getEndDate().isBefore(date)))
                    .findFirst().orElseThrow().getIrrigationSystem();
            DailyWaterBalance now = h.current(d);
            WaterBalanceResult r = now.result();
            WaterBalanceResult recomputed = CALCULATOR.calculate(now.inputs());
            if (!r.recommended()) {
                notRecommended = true;
            } else if (system == ManagementPlanIrrigationSystem.CENTER_PIVOT) {
                pivotRecommended = true;
            } else {
                sprinklerRecommended = true;
            }

            assertThat(now.revision()).isEqualTo(2);
            assertThat(r.irrigationSystem()).isEqualTo(system);
            assertThat(r.pivotTiming() != null)
                    .isEqualTo(system == ManagementPlanIrrigationSystem.CENTER_PIVOT && r.recommended());
            if (r.pivotTiming() != null) {
                assertThat(r.pivotTiming()).isEqualTo(PIVOT.select(r.waterDeficit()));
                assertThat(r.operatingTimeHours()).isEqualByComparingTo(r.pivotTiming().lapTimeHours());
            } else if (system == ManagementPlanIrrigationSystem.CENTER_PIVOT) {
                assertThat(r.operatingTimeHours().signum()).isZero();
            } else {
                assertThat(r.operatingTimeHours()).isEqualByComparingTo(recomputed.operatingTimeHours());
                if (!r.recommended()) {
                    assertThat(r.operatingTimeHours().signum()).isZero();
                }
            }
            // LA gravado preservado
            assertThat(r.appliedDepth()).isEqualByComparingTo(before.get(d - 1).result().appliedDepth());
        }
        // sem estes casos a propriedade passaria sem exercitar pivô recomendado, aspersor recomendado e dia não recomendado
        Statistics.label("CENTER_PIVOT recomendado").collect(pivotRecommended);
        Statistics.label("SPRINKLER recomendado").collect(sprinklerRecommended);
        Statistics.label("nao recomendado").collect(notRecommended);
        Statistics.label("CENTER_PIVOT recomendado").coverage(c -> c.check(true).percentage(p -> p >= 10.0));
        Statistics.label("SPRINKLER recomendado").coverage(c -> c.check(true).percentage(p -> p >= 10.0));
        Statistics.label("nao recomendado").coverage(c -> c.check(true).percentage(p -> p >= 10.0));
    }

    private static ManagementPlan plan(WaterBalanceServiceHarness h, int startDay, int interval,
                                       ManagementPlanIrrigationSystem system) {
        return new ManagementPlan(UUID.randomUUID(), h.areaId, h.crop.getId(), h.soil.getId(),
                scenarioDate(startDay), java.time.LocalDate.of(2999, 12, 31), true, new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("6")),
                new MinIrrigationInterval(interval), system);
    }
}
