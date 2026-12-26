package com.irrigation.application.service;

import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.domain.model.ManagementPlan;
import com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem;
import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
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

import static com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem.CENTER_PIVOT;
import static com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem.SPRINKLER;
import static com.irrigation.support.TestData.bd;
import static com.irrigation.support.TestData.scenarioDate;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Propriedade 18: o sistema gravado no balanço é o do plano do dia.
 *
 * <p>Dois ou três planos sequenciais da mesma área com sistemas gerados, 7 dias calculados com {@code calculate}.
 * Em seguida o sistema do primeiro plano é trocado e o {@code reprocess} gera a revisão 2: a revisão 1 mantém o
 * sistema antigo e a revisão 2 traz o novo.
 */
class RecordedIrrigationSystemPropertyTest {

    private static final int DAYS = 7;

    private static String mm(int hundredths) {
        return BigDecimal.valueOf(hundredths, 2).toPlainString();
    }

    // Feature: center-pivot-irrigation-timing, Property 18: Sistema gravado no balanço igual ao do plano do dia
    // **Validates: Requirements 12.1, 12.2, 12.6**
    @Property(tries = 100)
    void recordedSystemEqualsTheSystemOfTheDaysPlan(
            @ForAll @IntRange(min = 2, max = 3) int planCount,
            @ForAll @Size(3) List<ManagementPlanIrrigationSystem> systems,
            @ForAll @Size(3) List<@IntRange(min = 1, max = 3) Integer> intervals,
            @ForAll @IntRange(min = 2, max = 4) int secondStart,
            @ForAll @IntRange(min = 1, max = 3) int gap,
            @ForAll @Size(DAYS) List<@IntRange(min = 1, max = 2000) Integer> etp,
            @ForAll @Size(DAYS) List<@IntRange(min = 0, max = 500) Integer> precipitation,
            @ForAll @Size(DAYS) List<@IntRange(min = 0, max = 500) Integer> irrigation) {

        int thirdStart = secondStart + gap;
        WaterBalanceServiceHarness h = new WaterBalanceServiceHarness();
        h.registerBase(systems.get(0));
        for (int d = 1; d <= DAYS; d++) {
            h.weather.upsert(com.irrigation.support.TestData.dailyWeather(h.areaId, scenarioDate(d),
                    mm(etp.get(d - 1)), mm(precipitation.get(d - 1))));
            h.irrigation.upsert(com.irrigation.support.TestData.manualIrrigation(h.areaId, scenarioDate(d),
                    mm(irrigation.get(d - 1))));
        }

        h.plan.updateParameters(h.plan.getAvailabilityFactor(), h.plan.getSprinklerRate(),
                new MinIrrigationInterval(intervals.get(0)), systems.get(0));
        h.plan.close(scenarioDate(secondStart - 1));
        List<ManagementPlan> planList = new ArrayList<>();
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

        // calculate
        h.calculateDays(DAYS);
        ManagementPlanIrrigationSystem[] original = new ManagementPlanIrrigationSystem[DAYS];
        boolean pivotRecommended = false;
        boolean sprinklerRecommended = false;
        boolean notRecommended = false;
        for (int d = 1; d <= DAYS; d++) {
            original[d - 1] = systemOf(planList, scenarioDate(d));
            DailyWaterBalance b = h.current(d);
            assertThat(b.revision()).isEqualTo(1);
            assertConsistent(b, original[d - 1]);
            if (!b.result().recommended()) {
                notRecommended = true;
            } else if (original[d - 1] == CENTER_PIVOT) {
                pivotRecommended = true;
            } else {
                sprinklerRecommended = true;
            }
        }
        Statistics.label("CENTER_PIVOT recomendado").collect(pivotRecommended);
        Statistics.label("SPRINKLER recomendado").collect(sprinklerRecommended);
        Statistics.label("nao recomendado").collect(notRecommended);
        // sem estes casos a propriedade passaria sem exercitar pivô recomendado, aspersor recomendado e dia não recomendado
        Statistics.label("CENTER_PIVOT recomendado").coverage(c -> c.check(true).percentage(p -> p >= 10.0));
        Statistics.label("SPRINKLER recomendado").coverage(c -> c.check(true).percentage(p -> p >= 10.0));
        Statistics.label("nao recomendado").coverage(c -> c.check(true).percentage(p -> p >= 10.0));

        // troca o sistema do primeiro plano e reprocessa
        ManagementPlanIrrigationSystem swapped = systems.get(0) == SPRINKLER ? CENTER_PIVOT : SPRINKLER;
        h.replacePlanSystem(swapped);
        h.reprocessFrom(1);

        for (int d = 1; d <= DAYS; d++) {
            LocalDate date = scenarioDate(d);
            ManagementPlanIrrigationSystem expected = systemOf(planList, date);
            List<DailyWaterBalance> revisions = h.balances.findRevisions(h.areaId, date);
            assertThat(revisions).hasSize(2);
            DailyWaterBalance newer = revisions.get(0);
            DailyWaterBalance older = revisions.get(1);

            assertThat(newer.revision()).isEqualTo(2);
            assertThat(newer.current()).isTrue();
            assertThat(older.revision()).isEqualTo(1);
            assertThat(older.current()).isFalse();
            assertThat(newer.result().irrigationSystem()).isEqualTo(expected);
            assertThat(older.result().irrigationSystem()).isEqualTo(original[d - 1]);
            assertConsistent(newer, expected);
            assertConsistent(older, original[d - 1]);
            if (d < secondStart) {
                assertThat(newer.result().irrigationSystem()).isEqualTo(swapped);
                assertThat(older.result().irrigationSystem()).isEqualTo(systems.get(0));
            }
        }
    }

    private static void assertConsistent(DailyWaterBalance b, ManagementPlanIrrigationSystem system) {
        assertThat(b.result().irrigationSystem()).isEqualTo(system);
        if (b.result().pivotTiming() != null) {
            assertThat(b.result().irrigationSystem()).isEqualTo(CENTER_PIVOT);
        }
    }

    private static ManagementPlanIrrigationSystem systemOf(List<ManagementPlan> plans, LocalDate date) {
        return plans.stream()
                .filter(p -> !p.getStartDate().isAfter(date)
                        && (p.getEndDate() == null || !p.getEndDate().isBefore(date)))
                .findFirst().orElseThrow().getIrrigationSystem();
    }

    private static ManagementPlan plan(WaterBalanceServiceHarness h, int startDay, int interval,
                                       ManagementPlanIrrigationSystem system) {
        return new ManagementPlan(UUID.randomUUID(), h.areaId, h.crop.getId(), h.soil.getId(),
                scenarioDate(startDay), java.time.LocalDate.of(2999, 12, 31), true, new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("6")),
                new MinIrrigationInterval(interval), system);
    }
}
