package com.irrigation.application.service;

import com.irrigation.application.dto.ReprocessWaterBalanceInput;
import com.irrigation.application.dto.WaterBalanceOutput;
import com.irrigation.application.validation.ValidationFailedException;
import com.irrigation.domain.exception.BusinessRuleException;
import com.irrigation.domain.exception.ConflictException;
import com.irrigation.domain.exception.EntityNotFoundException;
import com.irrigation.domain.exception.PreconditionsNotMetException;
import com.irrigation.domain.exception.PreconditionsNotMetException.Code;
import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.domain.model.ManagementPlan;
import com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.domain.waterbalance.PivotDepthTable;
import com.irrigation.domain.waterbalance.PivotTimingCalculator;
import com.irrigation.domain.waterbalance.PivotTimingStatus;
import com.irrigation.domain.waterbalance.WaterBalanceResult;
import java.math.RoundingMode;
import com.irrigation.domain.waterbalance.NoRecommendationReason;
import com.irrigation.support.InMemoryDailyWaterBalanceRepository.InjectedFailureException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static com.irrigation.support.TestData.bd;
import static com.irrigation.support.TestData.scenarioDate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Testes unitários de {@link WaterBalanceService#reprocess} (Req 13, 12.6, 12.7), com o Cenário E de
 * requirements.md. O reprocessamento do harness roda numa transação simulada que desfaz tudo ao falhar.
 */
class WaterBalanceReprocessTest {

    private WaterBalanceServiceHarness h;

    @BeforeEach
    void setUp() {
        h = WaterBalanceServiceHarness.scenarioA(7);
    }

    private List<DailyWaterBalance> snapshot() {
        return h.balances.snapshot();
    }

    // ------------------------------------------------------------ Cenário E

    @Test
    @DisplayName("Cenário E: ETP do dia 2 corrigida e reprocesso a partir do dia 2 gera revisões 2 e preserva as antigas")
    void scenarioEReprocessesFromDayTwo() {
        h.calculateDays(7);
        List<DailyWaterBalance> originals = snapshot();
        h.setWeather(2, "7.50", "0");

        List<WaterBalanceOutput> out = h.reprocessFrom(2);

        // novas revisões, dias 2 a 7, em ordem cronológica
        assertThat(out).extracting(WaterBalanceOutput::date)
                .containsExactly(scenarioDate(2), scenarioDate(3), scenarioDate(4),
                        scenarioDate(5), scenarioDate(6), scenarioDate(7));
        assertThat(out).allSatisfy(o -> {
            assertThat(o.control().revision()).isEqualTo(2);
            assertThat(o.control().current()).isTrue();
        });

        String[] afdInitial = {"32", "26", "22", "35", "27", "23"};
        String[] afdFinal = {"26", "22", "35", "27", "23", "23"};
        // DH a partir do dia 2 = CAD × F (36) − AFDf; o LA do dia 3 (18) alimenta o Op3 do dia 4
        String[] deficit = {"10", "14", "1", "9", "13", "13"};
        for (int i = 0; i < 6; i++) {
            DailyWaterBalance stored = h.current(i + 2);
            assertThat(stored.revision()).isEqualTo(2);
            assertThat(stored.result().afdInitial()).isEqualByComparingTo(afdInitial[i]);
            assertThat(stored.result().afdFinal()).isEqualByComparingTo(afdFinal[i]);
            assertThat(stored.result().waterDeficit()).isEqualByComparingTo(deficit[i]);
            assertThat(out.get(i).id()).isEqualTo(stored.id());
        }
        // dia 2: ETc = 6, DH = 10 < 3 x TR (12): sem recomendação, motivo nulo, tempo zero
        assertThat(h.current(2).result().etc()).isEqualByComparingTo("6");
        assertThat(h.current(2).result().recommended()).isFalse();
        assertThat(h.current(2).result().noRecommendationReason()).isNull();
        assertThat(h.current(2).result().operatingTimeHours()).isEqualByComparingTo("0");
        assertThat(out.get(0).results().operatingTime().hours()).isEqualByComparingTo("0");
        // dia 3: DH = 14 >= 12, recomendado, 14 / 6 = 2,3333 h (2 h 20 min)
        assertThat(h.current(3).result().recommended()).isTrue();
        assertThat(h.current(3).result().operatingTimeHours()).isEqualByComparingTo("2.3333333333");
        assertThat(out.get(1).results().operatingTime().hours()).isEqualByComparingTo("2.3333");
        assertThat(out.get(1).results().operatingTime().wholeHours()).isEqualTo(2);
        assertThat(out.get(1).results().operatingTime().minutes()).isEqualTo(20);
        // o LA gravado é o fato da irrigação: a revisão nova do dia 3 mantém 18 (IM 5 + DH 13 original),
        // embora o DH recalculado seja 14
        assertThat(h.current(3).result().appliedDepth()).isEqualByComparingTo("18");
        // dia 5: DH = 9 < 12, sem recomendação
        assertThat(h.current(5).result().recommended()).isFalse();
        assertThat(h.current(5).result().operatingTimeHours()).isEqualByComparingTo("0");

        // dia 1 não foi tocado: continua revisão 1 corrente
        assertThat(h.current(1)).isEqualTo(originals.get(0));
        assertThat(h.balances.findRevisions(h.areaId, scenarioDate(1))).hasSize(1);

        // revisões antigas preservadas, sem alteração de valores, e não correntes
        for (int day = 2; day <= 7; day++) {
            List<DailyWaterBalance> revisions = h.balances.findRevisions(h.areaId, scenarioDate(day));
            assertThat(revisions).extracting(DailyWaterBalance::revision).containsExactly(2, 1);
            assertThat(revisions).extracting(DailyWaterBalance::current).containsExactly(true, false);
            assertThat(revisions.get(1)).isEqualTo(originals.get(day - 1).markNotCurrent());
            assertThat(revisions.get(1).result()).isEqualTo(originals.get(day - 1).result());
            assertThat(revisions.get(1).inputs()).isEqualTo(originals.get(day - 1).inputs());
        }
        assertThat(h.balances.count()).isEqualTo(13);
        assertThat(h.balances.countCurrent()).isEqualTo(7);
    }

    @Test
    @DisplayName("Cadeia por plano: reprocessar atravessando o início do segundo plano reinicia a cadeia em CAD × F")
    void reprocessAcrossSecondPlanRestartsTheChain() {
        h.calculateDays(3);
        h.startSecondPlanAt(4);
        h.calculateDay(4);
        h.calculateDay(5);
        List<DailyWaterBalance> originals = snapshot();
        h.setWeather(2, "7.50", "0");
        h.reprocessFrom(1);
        for (int day = 1; day <= 5; day++) {
            assertThat(h.current(day).revision()).isEqualTo(2);
            assertThat(h.current(day).inputs().firstDayOfPlan()).isEqualTo(day == 1 || day == 4);
        }
        assertThat(h.current(4).managementPlanId()).isNotEqualTo(h.current(3).managementPlanId());
        assertThat(h.current(4).result().afdInitial()).isEqualByComparingTo("36"); // CAD × F
        assertThat(h.current(5).result().afdInitial()).isEqualByComparingTo(h.current(4).result().afdFinal());
        assertThat(h.current(4).result().noRecommendationReason()).isNull();
        // a correção do dia 2 muda o primeiro plano, mas não propaga ao segundo
        assertThat(h.current(3).result().afdFinal()).isNotEqualByComparingTo(originals.get(2).result().afdFinal());
        assertThat(h.current(4).result()).isEqualTo(originals.get(3).result());
        assertThat(h.current(5).result()).isEqualTo(originals.get(4).result());
    }

    @Test
    @DisplayName("Cadeia por plano: reprocessar a partir do início do segundo plano não lê o plano anterior")
    void reprocessFromSecondPlanStartUsesCadTimesF() {
        h.calculateDays(3);
        h.startSecondPlanAt(4);
        h.calculateDay(4);
        h.calculateDay(5);
        h.reprocessFrom(4);
        assertThat(h.current(4).revision()).isEqualTo(2);
        assertThat(h.current(4).inputs().firstDayOfPlan()).isTrue();
        assertThat(h.current(4).inputs().previousAfdFinal()).isNull();
        assertThat(h.current(4).result().afdInitial()).isEqualByComparingTo("36");
        assertThat(h.current(3).revision()).isEqualTo(1);
    }

    @Test
    @DisplayName("Req 13.1: dias nunca calculados não são calculados pelo reprocessamento")
    void neverCalculatedDaysAreNotCalculated() {
        h.calculateDays(4);

        List<WaterBalanceOutput> out = h.reprocessFrom(2);

        assertThat(out).extracting(WaterBalanceOutput::date)
                .containsExactly(scenarioDate(2), scenarioDate(3), scenarioDate(4));
        assertThat(h.balances.findCurrent(h.areaId, scenarioDate(5))).isEmpty();
        assertThat(h.balances.count()).isEqualTo(7);
    }

    @Test
    @DisplayName("Req 13.2: reprocessar sem mudança de dados cria a revisão seguinte com os mesmos valores e o mesmo TR")
    void reprocessWithoutChangesKeepsValuesAndCycleDays() {
        h.calculateDays(3);
        List<DailyWaterBalance> before = snapshot();

        h.reprocessFrom(1);
        h.reprocessFrom(1);

        for (int day = 1; day <= 3; day++) {
            DailyWaterBalance now = h.current(day);
            DailyWaterBalance original = before.get(day - 1);
            assertThat(now.revision()).isEqualTo(3);
            assertThat(now.inputs().cycleContext()).isEqualTo(original.inputs().cycleContext());
            assertThat(now.result().afdInitial()).isEqualByComparingTo(original.result().afdInitial());
            assertThat(now.result().afdFinal()).isEqualByComparingTo(original.result().afdFinal());
            assertThat(h.balances.findRevisions(h.areaId, scenarioDate(day)))
                    .extracting(DailyWaterBalance::revision).containsExactly(3, 2, 1);
            assertThat(h.balances.findRevisions(h.areaId, scenarioDate(day)).stream()
                    .filter(DailyWaterBalance::current).count()).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("Req 13.3: reprocessar a partir do dia 1 reaplica CAD × F com o F vigente; a revisão antiga mantém o F antigo")
    void reprocessFromPlanStartUsesCurrentFactor() {
        h.calculateDays(2);
        h.replacePlanWithFactor("0.90");

        h.reprocessFrom(1);

        assertThat(h.current(1).inputs().availabilityFactor().value()).isEqualByComparingTo("0.90");
        assertThat(h.current(1).result().afdInitial()).isEqualByComparingTo("64.8");
        assertThat(h.current(2).result().afdInitial()).isEqualByComparingTo(h.current(1).result().afdFinal());
        DailyWaterBalance old = h.balances.findRevisions(h.areaId, scenarioDate(1)).get(1);
        assertThat(old.current()).isFalse();
        assertThat(old.inputs().availabilityFactor().value()).isEqualByComparingTo("0.50");
        assertThat(old.result().afdInitial()).isEqualByComparingTo("36");
    }

    @Test
    @DisplayName("Req 13.3: reprocessar a partir de data posterior usa a AFDf corrente do dia anterior")
    void reprocessFromLaterDateStartsFromPreviousCurrentAfdFinal() {
        h.calculateDays(4);
        h.setWeather(4, "10.00", "0");

        h.reprocessFrom(4);

        assertThat(h.current(4).result().afdInitial()).isEqualByComparingTo(h.current(3).result().afdFinal());
        // AFDi 23; Op1 = 23 − 8 = 15; Op3 = 15 + LA do dia 3 (18) = 33 <= 36; DH = 3
        assertThat(h.current(4).result().afdInitial()).isEqualByComparingTo("23");
        assertThat(h.current(4).result().afdFinal()).isEqualByComparingTo("33");
        assertThat(h.current(4).revision()).isEqualTo(2);
        assertThat(h.current(3).revision()).isEqualTo(1);
    }

    // ------------------------------------------------------------ Data não calculada

    @Test
    @DisplayName("Req 13.7: data inicial sem revisão corrente é 422 e nada é criado")
    void startDateNotCalculatedIsUnprocessable() {
        h.calculateDays(3);
        List<DailyWaterBalance> before = snapshot();

        for (int day : new int[]{4, 7}) {
            assertThatThrownBy(() -> h.reprocessFrom(day))
                    .isInstanceOf(BusinessRuleException.class)
                    .isNotInstanceOf(PreconditionsNotMetException.class)
                    .hasMessageContaining(scenarioDate(day).toString());
        }
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    @DisplayName("Req 13.7: área sem nenhum balanço calculado é 422")
    void areaWithoutBalancesIsUnprocessable() {
        assertThatThrownBy(() -> h.reprocessFrom(1)).isInstanceOf(BusinessRuleException.class);
        assertThat(h.balances.count()).isZero();
    }

    // ------------------------------------------------------------ Pré-condições (Req 13.4)

    @Test
    @DisplayName("Req 13.4: pré-condição violada num dia posterior aborta com a data violadora e não grava nada")
    void preconditionViolatedOnLaterDayAbortsWithoutWriting() {
        h.calculateDays(7);
        List<DailyWaterBalance> before = snapshot();
        h.setWeather(2, "7.50", "0"); // mudança válida que seria gravada nos dias 2 a 4
        h.weather.hide(scenarioDate(5));

        Throwable thrown = catchThrowable(() -> h.reprocessFrom(2));

        assertThat(thrown).isInstanceOf(PreconditionsNotMetException.class);
        PreconditionsNotMetException e = (PreconditionsNotMetException) thrown;
        assertThat(e.getDate()).isEqualTo(scenarioDate(5));
        assertThat(e.getPreconditions()).extracting(p -> p.code()).containsExactly(Code.WEATHER_MISSING);
        assertThat(snapshot()).isEqualTo(before);
        assertThat(h.balances.countCurrent()).isEqualTo(7);
    }

    @Test
    @DisplayName("Req 13.4: Irrigação Manual ausente no último dia também aborta tudo")
    void missingManualIrrigationOnLastDayAbortsEverything() {
        h.calculateDays(7);
        List<DailyWaterBalance> before = snapshot();
        h.irrigation.hide(scenarioDate(7));

        Throwable thrown = catchThrowable(() -> h.reprocessFrom(1));

        assertThat(thrown).isInstanceOf(PreconditionsNotMetException.class);
        assertThat(((PreconditionsNotMetException) thrown).getDate()).isEqualTo(scenarioDate(7));
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    @DisplayName("Req 13.4 e 11.5: solo e cultura incompletos no primeiro dia reprocessado são agregados e nada é gravado")
    void aggregatedPreconditionsOnFirstReprocessedDayAbort() {
        h.calculateDays(3);
        List<DailyWaterBalance> before = snapshot();
        h.replaceSoil(null, null, "1.2");
        h.replaceCrop(null, "400");

        Throwable thrown = catchThrowable(() -> h.reprocessFrom(2));

        assertThat(thrown).isInstanceOf(PreconditionsNotMetException.class);
        PreconditionsNotMetException e = (PreconditionsNotMetException) thrown;
        assertThat(e.getDate()).isEqualTo(scenarioDate(2));
        assertThat(e.getPreconditions()).extracting(p -> p.code())
                .containsExactly(Code.SOIL_FIELDS_MISSING, Code.CROP_FIELDS_MISSING);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    @DisplayName("Req 13.4 e 13.5: falha de gravação no meio das novas revisões desfaz a operação inteira")
    void persistenceFailureRollsBackTheWholeReprocess() {
        h.calculateDays(4);
        List<DailyWaterBalance> before = snapshot();
        h.balances.failOnInsertNumber(2);

        assertThatThrownBy(() -> h.reprocessFrom(1)).isInstanceOf(InjectedFailureException.class);

        assertThat(snapshot()).isEqualTo(before);
        assertThat(h.balances.countCurrent()).isEqualTo(4);
    }

    @Test
    @DisplayName("Req 13.4 e 13.5: falha ao marcar as revisões antigas também desfaz tudo")
    void markNotCurrentFailureRollsBack() {
        h.calculateDays(3);
        List<DailyWaterBalance> before = snapshot();
        h.balances.failOnMarkNotCurrent();

        assertThatThrownBy(() -> h.reprocessFrom(1)).isInstanceOf(InjectedFailureException.class);

        assertThat(snapshot()).isEqualTo(before);
    }

    // ------------------------------------------------------------ Ordem 400, 404, 409, 422

    @Test
    @DisplayName("Req 13: formato inválido é 400 antes de qualquer consulta")
    void invalidFormatIsBadRequest() {
        h.lock.setAvailable(false);

        assertThatThrownBy(() -> h.service.reprocess(UUID.randomUUID(), new ReprocessWaterBalanceInput(null)))
                .isInstanceOf(ValidationFailedException.class);
        assertThatThrownBy(() -> h.service.reprocess(h.areaId, null))
                .isInstanceOf(ValidationFailedException.class);
        assertThat(h.lock.callCount()).isZero();
    }

    @Test
    @DisplayName("Req 13: área inexistente é 404, antes do bloqueio")
    void unknownAreaIsNotFound() {
        h.lock.setAvailable(false);

        assertThatThrownBy(() -> h.service.reprocess(UUID.randomUUID(),
                new ReprocessWaterBalanceInput(scenarioDate(1))))
                .isInstanceOf(EntityNotFoundException.class);
        assertThat(h.lock.callCount()).isZero();
    }

    @Test
    @DisplayName("Req 13.8: bloqueio indisponível é 409 antes da verificação da data, sem criar revisão")
    void unavailableLockIsConflict() {
        h.calculateDays(3);
        List<DailyWaterBalance> before = snapshot();
        int callsBefore = h.lock.callCount();
        h.lock.setAvailable(false);

        // data 7 nunca calculada: só chegaria a 422 se o bloqueio fosse obtido
        assertThatThrownBy(() -> h.reprocessFrom(7)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> h.reprocessFrom(1)).isInstanceOf(ConflictException.class);

        assertThat(h.lock.callCount()).isEqualTo(callsBefore + 2);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    @DisplayName("Req 12.6: dados do plano alterados depois do cálculo só afetam revisões novas")
    void changesAfterCalculationOnlyAffectNewRevisions() {
        h.calculateDays(2);
        DailyWaterBalance day1 = h.current(1);
        h.replaceCrop("1.0", "400");
        h.replaceSoil("30", "15", "1.2");

        assertThat(h.current(1)).isEqualTo(day1);
        h.reprocessFrom(2);
        assertThat(h.current(1)).isEqualTo(day1);
        assertThat(h.current(2).inputs().kc().value()).isEqualByComparingTo(bd("1.0"));
        assertThat(h.balances.findRevisions(h.areaId, scenarioDate(2)).get(1).inputs().kc().value())
                .isEqualByComparingTo("0.8");
    }

    // ------------------------------------------------------------ LA imutável (spec afd-final)

    @Test
    @DisplayName("LA: reprocessar copia o LA gravado, mesmo que o DH recalculado mude; o dia seguinte usa o LA copiado")
    void reprocessKeepsRecordedAppliedDepth() {
        h.calculateDays(4);
        // original: dia 3 recomendado com DH 13 e IM 5 → LA 18; dia 4 usa LA 18 no Op3
        assertThat(h.current(3).result().appliedDepth()).isEqualByComparingTo("18");
        h.setWeather(2, "7.50", "0"); // o DH do dia 3 recalculado passa a 14

        h.reprocessFrom(2);

        assertThat(h.current(3).result().waterDeficit()).isEqualByComparingTo("14");
        // fato da irrigação preservado: LA continua 18, não 5 + 14 = 19
        assertThat(h.current(3).result().appliedDepth()).isEqualByComparingTo("18");
        // Op3 do dia 4 = Op1 (22 − 5 = 17) + LA do dia 3 (18) = 35
        assertThat(h.current(4).result().afdFinal()).isEqualByComparingTo("35");
        // e as revisões antigas mantêm o LA original
        assertThat(h.balances.findRevisions(h.areaId, scenarioDate(3)).get(1).result().appliedDepth())
                .isEqualByComparingTo("18");
    }

    @Test
    @DisplayName("LA: dia não recomendado na revisão antiga mantém LA 0 mesmo se o DH recalculado recomendar")
    void reprocessKeepsZeroAppliedDepthOfNonRecommendedDay() {
        h.calculateDays(2);
        assertThat(h.current(2).result().recommended()).isFalse();
        assertThat(h.current(2).result().appliedDepth()).isEqualByComparingTo("0");
        h.setWeather(2, "20.00", "0"); // ETc 16 → DH recalculado do dia 2 = 20 >= 12

        h.reprocessFrom(2);

        assertThat(h.current(2).result().waterDeficit()).isEqualByComparingTo("20");
        assertThat(h.current(2).result().recommended()).isTrue();
        assertThat(h.current(2).result().appliedDepth()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("LA: linha de metodologia anterior (sem LA gravado) recebe o LA calculado na primeira reprocessagem")
    void reprocessCalculatesAppliedDepthForPre3Rows() {
        h.calculateDays(3);
        h.balances.markNotCurrent(h.areaId, scenarioDate(1));
        List<DailyWaterBalance> legacy = new java.util.ArrayList<>();
        for (int day = 1; day <= 3; day++) {
            DailyWaterBalance b = h.balances.findRevisions(h.areaId, scenarioDate(day)).get(0);
            legacy.add(new DailyWaterBalance(UUID.randomUUID(), b.areaId(), b.date(), b.cropId(),
                    b.soilProfileId(), b.managementPlanId(), b.inputs(),
                    b.result().withAppliedDepth(BigDecimal.ZERO), b.calculatedAt(),
                    "WATER_BALANCE_AFD", "2.0", 2, true));
        }
        h.balances.insertAll(legacy);

        h.reprocessFrom(1);

        // dia 3: recomendado (DH 13 >= 12); LA 0 gravado não se aplica à metodologia 2.0 → LA = 5 + 13
        assertThat(h.current(3).revision()).isEqualTo(3);
        assertThat(h.current(3).result().recommended()).isTrue();
        assertThat(h.current(3).result().appliedDepth()).isEqualByComparingTo("18");
    }

    // ------------------------------------------------------------ Sistema de irrigação do plano (pivô central)

    private static final PivotTimingCalculator PIVOT = new PivotTimingCalculator(PivotDepthTable.standard());

    /**
     * Plano 1 (dias 1 a 3) e plano 2 (dias 4 a 7, taxa 10 mm/h) com os sistemas dados; o DH do dia 5 sobe a 21 mm
     * (cadeia nova do plano 2: AFDi do dia 4 = CAD × F = 36).
     * Reprocessa a partir do dia 1 e confere cada dia contra o sistema do plano daquele dia.
     */
    private void reprocessAcrossPlans(ManagementPlanIrrigationSystem first, ManagementPlanIrrigationSystem second) {
        WaterBalanceServiceHarness x = new WaterBalanceServiceHarness();
        x.registerBase(first);
        x.seedScenarioDays(7);
        x.setWeather(5, "20.00", "0");
        x.calculateDays(3);
        ManagementPlan plan2 = x.startSecondPlanAt(4);
        plan2.updateParameters(plan2.getAvailabilityFactor(), plan2.getSprinklerRate(),
                plan2.getMinIrrigationInterval(), second);
        for (int d = 4; d <= 7; d++) {
            x.calculateDay(d);
        }
        List<DailyWaterBalance> before = x.balances.snapshot();

        x.reprocessFrom(1);

        for (int d = 1; d <= 7; d++) {
            ManagementPlan plan = d <= 3 ? x.plan : plan2;
            ManagementPlanIrrigationSystem system = d <= 3 ? first : second;
            DailyWaterBalance now = x.current(d);
            WaterBalanceResult r = now.result();
            assertThat(now.revision()).isEqualTo(2);
            assertThat(now.methodologyVersion()).isEqualTo("5.0");
            assertThat(now.managementPlanId()).isEqualTo(plan.getId());
            assertThat(r.irrigationSystem()).isEqualTo(system);
            assertThat(r.pivotTiming() != null)
                    .isEqualTo(system == ManagementPlanIrrigationSystem.CENTER_PIVOT && r.recommended());
            if (!r.recommended()) {
                assertThat(r.operatingTimeHours()).isEqualByComparingTo("0");
            } else if (system == ManagementPlanIrrigationSystem.CENTER_PIVOT) {
                assertThat(r.pivotTiming()).isEqualTo(PIVOT.select(r.waterDeficit()));
                assertThat(r.operatingTimeHours()).isEqualByComparingTo(r.pivotTiming().lapTimeHours());
            } else {
                assertThat(r.operatingTimeHours()).isEqualByComparingTo(
                        r.waterDeficit().divide(plan.getSprinklerRate().value(), 10, RoundingMode.HALF_EVEN));
            }
            // LA gravado preservado e revisão antiga intacta
            assertThat(r.appliedDepth()).isEqualByComparingTo(before.get(d - 1).result().appliedDepth());
            assertThat(x.balances.findRevisions(x.areaId, scenarioDate(d)).get(1).result())
                    .isEqualTo(before.get(d - 1).result());
        }
        // os dois planos têm dia recomendado: dia 3 (DH 13) e dia 5 (DH 21, abaixo da lâmina máxima de 22,0 mm)
        assertThat(x.current(3).result().recommended()).isTrue();
        assertThat(x.current(5).result().recommended()).isTrue();
        assertThat(x.current(5).result().waterDeficit()).isEqualByComparingTo("21");
    }

    @Test
    @DisplayName("Req 8.3 e 8.10: reprocessar de pivô central para aspersor aplica o sistema de cada plano por dia")
    void reprocessAcrossCenterPivotThenSprinklerPlans() {
        reprocessAcrossPlans(ManagementPlanIrrigationSystem.CENTER_PIVOT, ManagementPlanIrrigationSystem.SPRINKLER);
    }

    @Test
    @DisplayName("Req 8.3 e 8.10: reprocessar de aspersor para pivô central aplica o sistema de cada plano por dia")
    void reprocessAcrossSprinklerThenCenterPivotPlans() {
        reprocessAcrossPlans(ManagementPlanIrrigationSystem.SPRINKLER, ManagementPlanIrrigationSystem.CENTER_PIVOT);
        // no plano de pivô, o dia 5 (DH 21) fica abaixo de 22,0 mm: configuração encontrada
    }

    @Test
    @DisplayName("Req 8.3 e 12.2: trocar o sistema do plano e reprocessar cria revisões novas; as antigas mantêm o sistema e o tempo")
    void changingThePlanSystemAffectsOnlyNewRevisions() {
        h.calculateDays(7);
        h.replacePlanSystem(com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem.CENTER_PIVOT);

        h.reprocessFrom(1);

        for (int d = 1; d <= 7; d++) {
            DailyWaterBalance now = h.current(d);
            DailyWaterBalance old = h.balances.findRevisions(h.areaId, scenarioDate(d)).get(1);
            assertThat(now.result().irrigationSystem()).isEqualTo(ManagementPlanIrrigationSystem.CENTER_PIVOT);
            assertThat(old.result().irrigationSystem()).isEqualTo(ManagementPlanIrrigationSystem.SPRINKLER);
            assertThat(old.result().pivotTiming()).isNull();
            assertThat(now.result().waterDeficit()).isEqualByComparingTo(old.result().waterDeficit());
            assertThat(now.result().appliedDepth()).isEqualByComparingTo(old.result().appliedDepth());
            if (old.result().recommended()) {
                assertThat(old.result().operatingTimeHours()).isEqualByComparingTo(
                        old.result().waterDeficit().divide(bd("6"), 10, RoundingMode.HALF_EVEN));
                assertThat(now.result().pivotTiming()).isNotNull();
            } else {
                assertThat(now.result().pivotTiming()).isNull();
                assertThat(now.result().operatingTimeHours()).isEqualByComparingTo("0");
            }
        }
    }

    @Test
    @DisplayName("Req 5.2, 5.3 e 8.4: reprocessar plano de pivô com REIRRIGATION_REQUIRED mantém DH, AFDf e LA e grava 74,40 h")
    void reprocessWithReirrigationRequiredKeepsBalanceAndRecords74Point40Hours() {
        WaterBalanceServiceHarness x = new WaterBalanceServiceHarness();
        x.registerBase(ManagementPlanIrrigationSystem.CENTER_PIVOT);
        x.plan.updateParameters(x.plan.getAvailabilityFactor(), x.plan.getSprinklerRate(),
                new MinIrrigationInterval(8), ManagementPlanIrrigationSystem.CENTER_PIVOT);
        x.seedScenarioDays(2);
        x.setWeather(2, "32.50", "0");
        x.calculateDays(2);
        DailyWaterBalance original = x.current(2);

        x.reprocessFrom(2);

        WaterBalanceResult r = x.current(2).result();
        assertThat(x.current(2).revision()).isEqualTo(2);
        assertThat(r.pivotTiming().status()).isEqualTo(PivotTimingStatus.REIRRIGATION_REQUIRED);
        assertThat(r.operatingTimeHours()).isEqualByComparingTo("74.40");
        assertThat(r.waterDeficit()).isEqualByComparingTo("30");
        assertThat(r.afdFinal()).isEqualByComparingTo(original.result().afdFinal());
        assertThat(r.afdFinal()).isEqualByComparingTo("6");
        assertThat(r.appliedDepth()).isEqualByComparingTo("30");
        assertThat(r.irrigationSystem()).isEqualTo(ManagementPlanIrrigationSystem.CENTER_PIVOT);
    }

    @Test
    @DisplayName("Req 8.5 e 8.6: linhas das versões 3.0 e 4.0 têm o LA copiado; a revisão nova sai na versão 4.0 com o sistema do plano")
    void appliedDepthIsCopiedFromVersion3AndLaterRows() {
        for (String version : new String[] {"3.0", "4.0"}) {
            WaterBalanceServiceHarness x = WaterBalanceServiceHarness.scenarioA(4, ManagementPlanIrrigationSystem.CENTER_PIVOT);
            x.calculateDays(4);
            x.balances.markNotCurrent(x.areaId, scenarioDate(1));
            List<DailyWaterBalance> rows = new java.util.ArrayList<>();
            for (int day = 1; day <= 4; day++) {
                DailyWaterBalance b = x.balances.findRevisions(x.areaId, scenarioDate(day)).get(0);
                WaterBalanceResult result = b.result();
                if (day == 3) {
                    result = result.withAppliedDepth(bd("7")); // LA gravado, diferente do IM + DH recalculado (18)
                }
                if ("3.0".equals(version)) {
                    // a versão 3.0 não gravava o sistema nem o pivô
                    result = new WaterBalanceResult(result.etc(), result.cad(), result.afdInitial(),
                            result.afdFinal(), result.waterDeficit(), result.appliedDepth(), result.recommended(),
                            result.noRecommendationReason(), result.operatingTimeHours());
                }
                rows.add(new DailyWaterBalance(UUID.randomUUID(), b.areaId(), b.date(), b.cropId(),
                        b.soilProfileId(), b.managementPlanId(), b.inputs(), result, b.calculatedAt(),
                        "WATER_BALANCE_AFD", version, 2, true));
            }
            x.balances.insertAll(rows);

            x.reprocessFrom(1);

            DailyWaterBalance day3 = x.current(3);
            assertThat(day3.revision()).isEqualTo(3);
            assertThat(day3.methodologyVersion()).as(version).isEqualTo("5.0");
            assertThat(day3.result().recommended()).as(version).isTrue();
            assertThat(day3.result().appliedDepth()).as(version).isEqualByComparingTo("7");
            assertThat(day3.result().waterDeficit()).as(version).isEqualByComparingTo("13");
            assertThat(day3.result().irrigationSystem()).as(version)
                    .isEqualTo(ManagementPlanIrrigationSystem.CENTER_PIVOT);
            assertThat(day3.result().pivotTiming()).as(version).isEqualTo(PIVOT.select(bd("13")));
            assertThat(x.current(1).result().irrigationSystem()).as(version)
                    .isEqualTo(ManagementPlanIrrigationSystem.CENTER_PIVOT);
            assertThat(x.current(1).result().pivotTiming()).as(version).isNull();
        }
    }
}
