package com.irrigation.application.service;

import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.support.InMemoryDailyWaterBalanceRepository;
import com.irrigation.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.irrigation.support.TestData.scenarioDate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Reprocessamento com cadeia independente por plano (spec water-balance-plan-chain-independence, Requisito 3):
 * plano de cada dia pelo {@code plan_id}, fronteira entre planos, tudo-ou-nada e LA já gravado.
 *
 * <p>Cenário A, plano 1 nos dias 1 a 3 e plano 2 a partir do dia 4 (mesma cultura e solo, F = 0,50, CAD × F = 36).
 */
class PlanChainReprocessTest {

    private WaterBalanceServiceHarness h;

    @BeforeEach
    void setUp() {
        h = WaterBalanceServiceHarness.scenarioA(7);
        h.calculateDays(3);
        h.startSecondPlanAt(4);
        for (int d = 4; d <= 6; d++) {
            h.calculateDay(d);
        }
    }

    @Test
    @DisplayName("Reprocessar a partir de um dia do meio do segundo plano lê o dia anterior do mesmo plano")
    void reprocessFromTheMiddleOfTheSecondPlanReadsThePreviousDayOfTheSamePlan() {
        DailyWaterBalance day4 = h.current(4);

        h.reprocessFrom(5);

        assertThat(h.current(4).revision()).isEqualTo(1);
        assertThat(h.current(5).revision()).isEqualTo(2);
        assertThat(h.current(5).inputs().firstDayOfPlan()).isFalse();
        assertThat(h.current(5).result().afdInitial()).isEqualByComparingTo(day4.result().afdFinal());
    }

    @Test
    @DisplayName("Reprocessar só o primeiro plano não muda o segundo; o plano inativo continua reprocessável")
    void reprocessingTheInactiveFirstPlanDoesNotChangeTheSecondPlan() {
        List<DailyWaterBalance> before = h.balances.snapshot();
        assertThat(h.plan.isActive()).isFalse();
        h.setWeather(1, "9.00", "0");

        h.reprocessFrom(1);

        assertThat(h.current(1).result().afdFinal()).isNotEqualByComparingTo(before.get(0).result().afdFinal());
        for (int d = 4; d <= 6; d++) {
            assertThat(h.current(d).revision()).isEqualTo(2);
            assertThat(h.current(d).result()).as("dia %s", d).isEqualTo(before.get(d - 1).result());
        }
    }

    @Test
    @DisplayName("LA já gravado é preservado nos dois planos ao reprocessar atravessando a troca")
    void recordedAppliedDepthIsKeptInBothPlans() {
        List<DailyWaterBalance> before = h.balances.snapshot();
        h.setWeather(5, "20.00", "0");

        h.reprocessFrom(1);

        for (int d = 1; d <= 6; d++) {
            assertThat(h.current(d).result().appliedDepth()).as("LA do dia %s", d)
                    .isEqualByComparingTo(before.get(d - 1).result().appliedDepth());
        }
    }

    @Test
    @DisplayName("Falha em um dia do segundo plano desfaz o reprocessamento inteiro (tudo-ou-nada)")
    void failureInTheSecondPlanRollsBackEverything() {
        List<DailyWaterBalance> before = h.balances.snapshot();
        h.balances.failOnInsertNumber(5);

        assertThatThrownBy(() -> h.reprocessFrom(1))
                .isInstanceOf(InMemoryDailyWaterBalanceRepository.InjectedFailureException.class);

        assertThat(h.balances.snapshot()).isEqualTo(before);
        for (int d = 1; d <= 6; d++) {
            assertThat(h.current(d).revision()).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("Dia anterior de outro plano no meio de uma cadeia é recusado no reprocessamento (422), sem gravar")
    void previousDayOfAnotherPlanIsRefusedInReprocess() {
        // o dia 6 passa a pertencer a um terceiro plano que começa no dia 5: o dia 6 não é o primeiro dele e o dia 5
        // é do plano 2, então a cadeia do terceiro plano não tem o dia anterior
        var third = TestData.managementPlan(h.areaId, h.crop.getId(), h.soil.getId(), scenarioDate(5));
        h.plans.save(third);
        DailyWaterBalance day6 = h.current(6);
        h.balances.markNotCurrent(h.areaId, scenarioDate(6));
        h.balances.insert(new DailyWaterBalance(java.util.UUID.randomUUID(), h.areaId, day6.date(), day6.cropId(),
                day6.soilProfileId(), third.getId(), day6.inputs(), day6.result(), day6.calculatedAt(),
                day6.methodologyId(), day6.methodologyVersion(), day6.revision() + 1, true));
        List<DailyWaterBalance> before = h.balances.snapshot();

        assertThatThrownBy(() -> h.reprocessFrom(1))
                .isInstanceOf(com.irrigation.domain.exception.BusinessRuleException.class)
                .hasMessageContaining(third.getId().toString())
                .hasMessageContaining(scenarioDate(5).toString());

        assertThat(h.balances.snapshot()).isEqualTo(before);
    }
}
