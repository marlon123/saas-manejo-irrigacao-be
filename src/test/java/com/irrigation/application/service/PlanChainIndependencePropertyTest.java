package com.irrigation.application.service;

import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.support.TestData;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

import static com.irrigation.support.TestData.scenarioDate;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Propriedade: a cadeia de um plano não depende dos balanços do plano anterior (spec
 * water-balance-plan-chain-independence, Requisitos 1.1, 1.3 e 3.2).
 *
 * <p>Duas áreas com os mesmos cadastros e o mesmo segundo plano (início no dia {@code secondStart}) e a mesma
 * meteorologia e IM nos dias do segundo plano. Na primeira área, os dias do primeiro plano são calculados com
 * meteorologia e IM arbitrárias; na segunda, nenhum dia do primeiro plano é calculado. Os balanços do segundo
 * plano são iguais nas duas, no cálculo e depois do reprocessamento a partir do dia 1.
 */
class PlanChainIndependencePropertyTest {

    private static final int DAYS = 7;

    private static String mm(int hundredths) {
        return BigDecimal.valueOf(hundredths, 2).toPlainString();
    }

    // Feature: water-balance-plan-chain-independence, Property: cadeia independente por plano
    @Property(tries = 100)
    void secondPlanChainDoesNotDependOnTheFirstPlan(
            @ForAll @IntRange(min = 2, max = 5) int secondStart,
            @ForAll @Size(DAYS) List<@IntRange(min = 1, max = 2000) Integer> etp,
            @ForAll @Size(DAYS) List<@IntRange(min = 0, max = 1500) Integer> precipitation,
            @ForAll @Size(DAYS) List<@IntRange(min = 0, max = 800) Integer> irrigation,
            @ForAll @Size(DAYS) List<@IntRange(min = 1, max = 2000) Integer> otherEtp) {

        WaterBalanceServiceHarness withHistory = WaterBalanceServiceHarness.scenarioA(DAYS);
        WaterBalanceServiceHarness withoutHistory = WaterBalanceServiceHarness.scenarioA(DAYS);
        for (int d = 1; d <= DAYS; d++) {
            // dias do segundo plano: mesmos dados nas duas áreas
            seed(withHistory, d, etp.get(d - 1), precipitation.get(d - 1), irrigation.get(d - 1));
            seed(withoutHistory, d, etp.get(d - 1), precipitation.get(d - 1), irrigation.get(d - 1));
            if (d < secondStart) {
                // dias do primeiro plano: dados diferentes só na área com histórico
                seed(withHistory, d, otherEtp.get(d - 1), irrigation.get(d - 1), precipitation.get(d - 1));
            }
        }

        for (int d = 1; d < secondStart; d++) {
            withHistory.calculateDay(d);
        }
        withHistory.startSecondPlanAt(secondStart);
        withoutHistory.startSecondPlanAt(secondStart);
        for (int d = secondStart; d <= DAYS; d++) {
            withHistory.calculateDay(d);
            withoutHistory.calculateDay(d);
        }
        assertSameSecondPlan(withHistory, withoutHistory, secondStart);

        withHistory.reprocessFrom(1);
        withoutHistory.reprocessFrom(secondStart);
        assertSameSecondPlan(withHistory, withoutHistory, secondStart);
    }

    private static void seed(WaterBalanceServiceHarness h, int day, int etp, int precipitation, int irrigation) {
        h.setWeather(day, mm(etp), mm(precipitation));
        h.irrigation.upsert(TestData.manualIrrigation(h.areaId, scenarioDate(day), mm(irrigation)));
    }

    private static void assertSameSecondPlan(WaterBalanceServiceHarness a, WaterBalanceServiceHarness b,
                                             int secondStart) {
        for (int d = secondStart; d <= DAYS; d++) {
            DailyWaterBalance x = a.current(d);
            DailyWaterBalance y = b.current(d);
            assertThat(x.inputs().firstDayOfPlan()).isEqualTo(d == secondStart);
            assertThat(x.result()).as("resultado do dia %s", d).isEqualTo(y.result());
            assertThat(x.inputs().previousAfdFinal()).as("AFDf anterior do dia %s", d)
                    .isEqualTo(y.inputs().previousAfdFinal());
        }
    }
}
