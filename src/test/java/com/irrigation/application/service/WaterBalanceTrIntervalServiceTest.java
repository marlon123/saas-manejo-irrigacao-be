package com.irrigation.application.service;

import com.irrigation.application.dto.WaterBalanceOutput;
import com.irrigation.domain.exception.PreconditionsNotMetException;
import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.domain.model.ManagementPlan;
import com.irrigation.domain.model.valueobjects.AppliedIrrigationDepth;
import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.BulkDensity;
import com.irrigation.domain.model.valueobjects.EtpDepth;
import com.irrigation.domain.model.valueobjects.GravimetricWaterContent;
import com.irrigation.domain.model.valueobjects.Kc;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.domain.model.valueobjects.PrecipitationDepth;
import com.irrigation.domain.model.valueobjects.RootDepth;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import com.irrigation.domain.waterbalance.NoRecommendationReason;
import com.irrigation.domain.waterbalance.WaterBalanceInputs;
import com.irrigation.domain.waterbalance.WaterBalanceResult;
import com.irrigation.support.InMemoryDailyWaterBalanceRepository;
import com.irrigation.support.TestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.irrigation.application.service.TrIntervalScenario.april;
import static com.irrigation.support.TestData.bd;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Testes de serviço da regra do intervalo mínimo de rega (TR): {@code cycleDay} derivado, referência pela
 * última recomendação do plano e reprocessamento em cascata, sobre o cenário do anexo (seção 3):
 * CAD = 40 mm, CAD × F = 20 mm, ETc = 8 mm, taxa de 5 mm/h e plano em 15/04/2026.
 *
 * <p>Valores de referência (IM = 0): AFDf do dia {@code d} = 12 − 8 × (d − 15); DH = 8 em 15/04 e
 * {@code 20 − AFDf} nos demais (16, 24, 32, 40, 48, 56, 64, 72 de 16 a 23/04).
 */
class WaterBalanceTrIntervalServiceTest {

    private static final String MIN_INTERVAL = "MIN_IRRIGATION_INTERVAL_NOT_REACHED";

    // ------------------------------------------------------------ cycleDay e referência derivados

    @Test
    @DisplayName("cycleDay, TR e daysSinceReference são derivados e devolvidos; versão 2.0 (cenário 3.1)")
    void cycleDayAndReferenceAreDerivedFromThePlan() {
        TrIntervalScenario s = TrIntervalScenario.create(4, 16);

        WaterBalanceOutput first = s.calculate(april(15));
        s.calculateRange(april(16), april(18));
        WaterBalanceOutput day19 = s.calculate(april(19));

        assertThat(first.cycleDay()).isEqualTo(1);
        assertThat(first.inputs().daysSinceReference()).isZero();
        assertThat(day19.cycleDay()).isEqualTo(5);
        assertThat(day19.inputs().minIrrigationIntervalDays()).isEqualTo(4);
        assertThat(day19.inputs().daysSinceReference()).isEqualTo(4);
        assertThat(day19.results().irrigationRecommended()).isTrue();
        assertThat(s.stored(april(19)).methodologyVersion()).isEqualTo("2.0");
        assertThat(s.deficitOf(april(19))).isEqualByComparingTo("40");
        assertThat(s.stored(april(19)).result().operatingTimeHours()).isEqualByComparingTo("8.0000000000");
        for (int d = 16; d <= 18; d++) {
            assertThat(s.recommended(april(d))).as("recomendado em %d/04", d).isFalse();
            assertThat(s.reason(april(d))).isEqualTo(MIN_INTERVAL);
            assertThat(s.daysSinceReference(april(d))).isEqualTo(d - 15);
        }
    }

    @Test
    @DisplayName("PA-19: IM > 0 sem recomendação não vira referência; a de 20/04 continua 15/04 (daysSinceReference = 5)")
    void manualIrrigationIsNotAReference() {
        TrIntervalScenario s = TrIntervalScenario.create(4, 16);
        s.setManualIrrigation(april(19), "40");

        s.calculateRange(april(15), april(24));

        // 19/04: AFDf = -12 + 40 - 8 = 20, DH = 0, sem recomendação e sem motivo
        assertThat(s.stored(april(19)).result().afdFinal()).isEqualByComparingTo("20");
        assertThat(s.deficitOf(april(19))).isEqualByComparingTo("0");
        assertThat(s.recommended(april(19))).isFalse();
        assertThat(s.reason(april(19))).isNull();
        assertThat(s.daysSinceReference(april(19))).isEqualTo(4);
        // 20/04 usa a referência 15/04
        assertThat(s.daysSinceReference(april(20))).isEqualTo(5);
        assertThat(s.recommended(april(20))).isTrue();
        assertThat(s.deficitOf(april(20))).isEqualByComparingTo("8");
        assertThat(s.stored(april(20)).result().operatingTimeHours()).isEqualByComparingTo("1.6000000000");
        // depois da recomendação de 20/04 a referência passa a ser 20/04
        for (int d = 21; d <= 23; d++) {
            assertThat(s.recommended(april(d))).isFalse();
            assertThat(s.daysSinceReference(april(d))).isEqualTo(d - 20);
            assertThat(s.reason(april(d))).isEqualTo(MIN_INTERVAL);
        }
        assertThat(s.recommended(april(24))).isTrue();
        assertThat(s.deficitOf(april(24))).isEqualByComparingTo("40");
        assertThat(s.stored(april(24)).result().operatingTimeHours()).isEqualByComparingTo("8.0000000000");
    }

    @Test
    @DisplayName("Troca de plano (cenário 3.3): cycleDay e referência reiniciam, TR é o do plano B e o plano A não conta")
    void planSwitchIgnoresRecommendationsOfThePreviousPlan() {
        TrIntervalScenario s = TrIntervalScenario.create(4, 16);
        s.h.plan.close(april(25));
        ManagementPlan planB = new ManagementPlan(UUID.randomUUID(), s.h.areaId, s.h.crop.getId(),
                s.h.soil.getId(), april(26), new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("5")),
                new MinIrrigationInterval(2));
        s.h.plans.save(planB);

        s.calculateRange(april(15), april(28));

        // plano A: recomendações em 19 e 23 (TR = 4)
        assertThat(s.recommended(april(19))).isTrue();
        assertThat(s.recommended(april(23))).isTrue();
        assertThat(s.daysSinceReference(april(25))).isEqualTo(2);
        // 26/04: primeiro dia do plano B, AFDi continua a AFDf de 25/04, referência na própria data
        DailyWaterBalance d26 = s.stored(april(26));
        assertThat(d26.managementPlanId()).isEqualTo(planB.getId());
        assertThat(s.cycleDay(april(26))).isEqualTo(1);
        assertThat(d26.inputs().firstDayOfFirstPlan()).isFalse();
        assertThat(d26.result().afdInitial()).isEqualByComparingTo(s.stored(april(25)).result().afdFinal());
        assertThat(d26.inputs().cycleContext().minIrrigationInterval().value()).isEqualTo(2);
        assertThat(s.daysSinceReference(april(26))).isZero();
        assertThat(d26.result().recommended()).isFalse();
        assertThat(s.reason(april(26))).isEqualTo(MIN_INTERVAL);
        // 27/04 ainda bloqueado e 28/04 já pode recomendar (referência 26/04, TR = 2)
        assertThat(s.cycleDay(april(27))).isEqualTo(2);
        assertThat(s.daysSinceReference(april(27))).isEqualTo(1);
        assertThat(s.recommended(april(27))).isFalse();
        assertThat(s.cycleDay(april(28))).isEqualTo(3);
        assertThat(s.daysSinceReference(april(28))).isEqualTo(2);
        assertThat(s.recommended(april(28))).isTrue();
    }

    @Test
    @DisplayName("Início de plano não consulta o repositório; fora dele, uma consulta pela data do dia")
    void planStartDoesNotQueryTheRepository() {
        CountingBalances balances = new CountingBalances();
        TrIntervalScenario s = TrIntervalScenario.create(balances, 4, 16);

        s.calculate(april(15));
        assertThat(balances.queriedBefore).isEmpty();

        s.calculate(april(16));
        assertThat(balances.queriedBefore).containsExactly(april(16));

        s.calculateRange(april(17), april(18));
        balances.queriedBefore.clear();

        // reprocessar a partir do início do plano: nenhuma consulta
        s.reprocess(april(15));
        assertThat(balances.queriedBefore).isEmpty();

        // reprocessar a partir do meio do plano: uma consulta, estritamente anterior à data inicial
        s.reprocess(april(17));
        assertThat(balances.queriedBefore).containsExactly(april(17));
    }

    // ------------------------------------------------------------ reprocessamento

    @Test
    @DisplayName("Cenário 3.4: corrigir o IM de 19/04 para 40 e reprocessar propaga a cascata de referências")
    void reprocessCascadesReferenceChangesEndToEnd() {
        TrIntervalScenario s = TrIntervalScenario.create(4, 16);
        s.calculateRange(april(15), april(24));
        List<DailyWaterBalance> before = s.h.balances.snapshot();
        assertThat(s.recommended(april(19))).isTrue();
        assertThat(s.recommended(april(23))).isTrue();
        s.setManualIrrigation(april(19), "40");

        List<WaterBalanceOutput> out = s.reprocess(april(19));

        assertThat(out).extracting(WaterBalanceOutput::date).containsExactly(
                april(19), april(20), april(21), april(22), april(23), april(24));
        // 15 a 18/04 inalterados (revisão 1)
        for (int d = 15; d <= 18; d++) {
            assertThat(s.stored(april(d))).isEqualTo(before.get(d - 15));
        }
        // 19/04 deixa de recomendar: DH = 0, sem motivo
        assertThat(s.stored(april(19)).revision()).isEqualTo(2);
        assertThat(s.deficitOf(april(19))).isEqualByComparingTo("0");
        assertThat(s.recommended(april(19))).isFalse();
        assertThat(s.reason(april(19))).isNull();
        // 20/04 passa a recomendar (referência 15/04)
        assertThat(s.daysSinceReference(april(20))).isEqualTo(5);
        assertThat(s.recommended(april(20))).isTrue();
        assertThat(s.deficitOf(april(20))).isEqualByComparingTo("8");
        // 21 a 23/04 bloqueiam (referência 20/04), inclusive 23/04, que antes recomendava
        for (int d = 21; d <= 23; d++) {
            assertThat(s.daysSinceReference(april(d))).isEqualTo(d - 20);
            assertThat(s.recommended(april(d))).as("recomendado em %d/04", d).isFalse();
            assertThat(s.reason(april(d))).isEqualTo(MIN_INTERVAL);
        }
        // 24/04 recomenda (referência 20/04)
        assertThat(s.daysSinceReference(april(24))).isEqualTo(4);
        assertThat(s.recommended(april(24))).isTrue();
        assertThat(s.deficitOf(april(24))).isEqualByComparingTo("40");
        assertThat(s.stored(april(24)).result().operatingTimeHours()).isEqualByComparingTo("8.0000000000");
        assertThat(s.stored(april(24)).methodologyVersion()).isEqualTo("2.0");
        // revisões antigas preservadas e não correntes
        assertThat(s.h.balances.findRevisions(s.h.areaId, april(23))).extracting(DailyWaterBalance::revision)
                .containsExactly(2, 1);
        assertThat(s.h.balances.countCurrent()).isEqualTo(10);
    }

    @Test
    @DisplayName("Recomendação removida mantém a referência anterior: 24/04 continua usando 19/04")
    void removedRecommendationKeepsThePreviousReference() {
        TrIntervalScenario s = TrIntervalScenario.create(4, 16);
        s.calculateRange(april(15), april(24));
        assertThat(s.recommended(april(23))).isTrue();
        assertThat(s.daysSinceReference(april(24))).isEqualTo(1);
        // IM = 75 em 23/04: AFDf = -44 + 75 - 8 = 23, DH = -3 (deixa de recomendar); AFDf de 24/04 = 15, DH = 5
        s.setManualIrrigation(april(23), "75");

        s.reprocess(april(23));

        assertThat(s.deficitOf(april(23))).isEqualByComparingTo("-3");
        assertThat(s.recommended(april(23))).isFalse();
        assertThat(s.daysSinceReference(april(23))).isEqualTo(4);
        // a referência de 24/04 é 19/04 (a recomendação de 23/04 desapareceu), não 23/04
        assertThat(s.daysSinceReference(april(24))).isEqualTo(5);
        assertThat(s.deficitOf(april(24))).isEqualByComparingTo("5");
        assertThat(s.recommended(april(24))).isTrue();
    }

    @Test
    @DisplayName("Balanço legado serve de referência: revisão V6 recomendada em 18/04 bloqueia 19/04 a 21/04")
    void legacyBalanceActsAsReference() {
        TrIntervalScenario s = TrIntervalScenario.create(4, 16);
        // legado (regra antiga): cada dia com DH > 0 foi recomendado, sem contexto do ciclo
        s.h.balances.insert(legacy(s, april(15), true, "20", "12", false));
        s.h.balances.insert(legacy(s, april(16), false, "12", "4", true));
        s.h.balances.insert(legacy(s, april(17), false, "4", "-4", true));
        s.h.balances.insert(legacy(s, april(18), false, "-4", "-12", true));

        s.calculateRange(april(19), april(22));

        // sem o legado, 19/04 recomendaria (referência 15/04); com ele, a referência é 18/04
        assertThat(s.stored(april(18)).inputs().cycleContext()).isNull();
        assertThat(s.daysSinceReference(april(19))).isEqualTo(1);
        assertThat(s.recommended(april(19))).isFalse();
        assertThat(s.reason(april(19))).isEqualTo(MIN_INTERVAL);
        assertThat(s.cycleDay(april(19))).isEqualTo(5);
        assertThat(s.daysSinceReference(april(22))).isEqualTo(4);
        assertThat(s.recommended(april(22))).isTrue();

        // reprocessar a partir de 20/04 enxerga o legado de 18/04 como referência da cadeia nova
        s.reprocess(april(20));
        assertThat(s.daysSinceReference(april(20))).isEqualTo(2);
        assertThat(s.recommended(april(20))).isFalse();
        assertThat(s.daysSinceReference(april(22))).isEqualTo(4);
        assertThat(s.recommended(april(22))).isTrue();
        // o legado não é tocado
        assertThat(s.stored(april(18)).revision()).isEqualTo(1);
        assertThat(s.stored(april(18)).inputs().cycleContext()).isNull();
    }

    @Test
    @DisplayName("TR atualizado no plano vale no reprocessamento: TR = 2 recomenda 17/04 e 19/04")
    void updatedTrIsUsedByTheReprocess() {
        TrIntervalScenario s = TrIntervalScenario.create(4, 16);
        s.calculateRange(april(15), april(19));
        assertThat(s.recommended(april(17))).isFalse();
        s.h.plan.updateParameters(s.h.plan.getAvailabilityFactor(), s.h.plan.getSprinklerRate(),
                new MinIrrigationInterval(2));

        s.reprocess(april(15));

        for (int d = 15; d <= 19; d++) {
            assertThat(s.stored(april(d)).inputs().cycleContext().minIrrigationInterval().value()).isEqualTo(2);
            assertThat(s.stored(april(d)).revision()).isEqualTo(2);
        }
        assertThat(s.recommended(april(16))).isFalse();
        assertThat(s.recommended(april(17))).isTrue();
        assertThat(s.recommended(april(18))).isFalse();
        assertThat(s.daysSinceReference(april(18))).isEqualTo(1);
        assertThat(s.recommended(april(19))).isTrue();
    }

    @Test
    @DisplayName("Pré-condição violada em 19/04 aborta o reprocessamento inteiro: nada é gravado")
    void reprocessAbortsAllOrNothing() {
        TrIntervalScenario s = TrIntervalScenario.create(4, 16);
        s.calculateRange(april(15), april(20));
        List<DailyWaterBalance> before = s.h.balances.snapshot();
        s.setManualIrrigation(april(16), "40"); // mudança válida que seria gravada
        s.h.weather.hide(april(19));

        Throwable thrown = catchThrowable(() -> s.reprocess(april(16)));

        assertThat(thrown).isInstanceOf(PreconditionsNotMetException.class);
        assertThat(((PreconditionsNotMetException) thrown).getDate()).isEqualTo(april(19));
        assertThat(s.h.balances.snapshot()).isEqualTo(before);
        assertThat(s.h.balances.countCurrent()).isEqualTo(6);
    }

    // ------------------------------------------------------------ apoio

    /** Balanço gravado pela regra antiga (sem contexto do ciclo), nas entradas do cenário do anexo. */
    private static DailyWaterBalance legacy(TrIntervalScenario s, LocalDate date, boolean firstDay, String afdInitial,
                                            String afdFinal, boolean recommended) {
        BigDecimal initial = bd(afdInitial);
        WaterBalanceInputs inputs = new WaterBalanceInputs(
                new EtpDepth(bd("8")), new PrecipitationDepth(bd("0")), new AppliedIrrigationDepth(bd("0")),
                new GravimetricWaterContent(bd("30")), new GravimetricWaterContent(bd("20")),
                new BulkDensity(bd("1.0")), new RootDepth(bd("400")), new Kc(bd("1.0")),
                new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("5")),
                firstDay, firstDay ? null : initial, null);
        WaterBalanceResult result = new WaterBalanceResult(bd("8"), bd("40"), initial, bd(afdFinal),
                initial.subtract(bd(afdFinal)), recommended,
                firstDay ? NoRecommendationReason.FIRST_DAY_OF_FIRST_CYCLE : null,
                recommended ? bd("1.6") : BigDecimal.ZERO);
        return new DailyWaterBalance(UUID.randomUUID(), s.h.areaId, date, s.h.crop.getId(), s.h.soil.getId(),
                s.h.plan.getId(), inputs, result, TestData.fixedClock().instant(), "water-balance", "1.0", 1, true);
    }

    /** Repositório em memória que registra as datas limite das consultas de referência. */
    private static final class CountingBalances extends InMemoryDailyWaterBalanceRepository {
        final List<LocalDate> queriedBefore = new ArrayList<>();

        @Override
        public synchronized Optional<LocalDate> findLastRecommendedDate(UUID managementPlanId, LocalDate before) {
            queriedBefore.add(before);
            return super.findLastRecommendedDate(managementPlanId, before);
        }
    }
}
