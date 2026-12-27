package com.irrigation.application.service;

import com.irrigation.support.TestUsers;

import static com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem.CENTER_PIVOT;
import static com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem.SPRINKLER;

import com.irrigation.application.dto.CalculateWaterBalanceInput;
import com.irrigation.application.dto.WaterBalanceOutput;
import com.irrigation.application.validation.FieldViolation;
import com.irrigation.application.validation.ValidationFailedException;
import com.irrigation.domain.exception.BusinessRuleException;
import com.irrigation.domain.exception.ConflictException;
import com.irrigation.domain.exception.EntityNotFoundException;
import com.irrigation.domain.exception.PreconditionsNotMetException;
import com.irrigation.domain.exception.PreconditionsNotMetException.Code;
import com.irrigation.domain.exception.PreconditionsNotMetException.Precondition;
import com.irrigation.domain.model.Area;
import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.domain.model.enums.IrrigationSystemType;
import com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.domain.waterbalance.PivotDepthTable;
import com.irrigation.domain.waterbalance.PivotTimingCalculator;
import com.irrigation.domain.waterbalance.PivotTimingResult;
import com.irrigation.domain.waterbalance.PivotTimingStatus;
import com.irrigation.domain.waterbalance.WaterBalanceResult;
import com.irrigation.support.InMemoryAreaRepository;
import com.irrigation.support.InMemoryRecommendationRepository;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Optional;
import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import com.irrigation.domain.waterbalance.NoRecommendationReason;
import com.irrigation.domain.waterbalance.WaterBalanceCalculator;
import com.irrigation.support.InMemoryDailyWaterBalanceRepository.InjectedFailureException;
import com.irrigation.domain.model.ManagementPlan;
import com.irrigation.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.irrigation.support.TestData.bd;
import static com.irrigation.support.TestData.scenarioDate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Testes unitários do cálculo diário de {@link WaterBalanceService#calculate} (Req 7, 8, 11, 12 e 15),
 * com os Cenários A, B e D de requirements.md. O reprocessamento fica em {@link WaterBalanceReprocessTest}.
 */
class WaterBalanceServiceTest {

    private WaterBalanceServiceHarness h;

    @BeforeEach
    void setUp() {
        h = WaterBalanceServiceHarness.scenarioA(7);
    }

    private static CalculateWaterBalanceInput request(int dayNumber) {
        return new CalculateWaterBalanceInput(scenarioDate(dayNumber), null);
    }

    private static List<Code> codes(PreconditionsNotMetException e) {
        return e.getPreconditions().stream().map(Precondition::code).toList();
    }

    private PreconditionsNotMetException preconditionsFailure(int dayNumber) {
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> h.calculateDay(dayNumber));
        assertThat(thrown).isInstanceOf(PreconditionsNotMetException.class);
        return (PreconditionsNotMetException) thrown;
    }

    // ------------------------------------------------------------ Ordem das verificações

    @Test
    @DisplayName("Req 11.6/11.8: formato inválido é 400 no campo date e não consulta área nem bloqueio")
    void invalidFormatIsRejectedBeforeAnyLookup() {
        UUID unknownArea = UUID.randomUUID();

        assertThatThrownBy(() -> h.service.calculate(unknownArea, new CalculateWaterBalanceInput(null, null)))
                .isInstanceOf(ValidationFailedException.class)
                .satisfies(e -> assertThat(((ValidationFailedException) e).getViolations())
                        .extracting(FieldViolation::field)
                        .containsExactly("date"));

        assertThat(h.lock.callCount()).isZero();
        assertThat(h.balances.count()).isZero();
    }

    @Test
    @DisplayName("Corpo nulo é 400; o cycleDay não é exigido (é derivado do plano)")
    void nullBodyIsRejectedAndCycleDayIsNotRequired() {
        assertThatThrownBy(() -> h.service.calculate(h.areaId, null))
                .isInstanceOf(ValidationFailedException.class);
        assertThat(h.balances.count()).isZero();

        // sem cycleDay no corpo o cálculo segue, e o dia do ciclo vem do plano
        WaterBalanceOutput out = h.service.calculate(h.areaId, request(1));
        assertThat(out.cycleDay()).isEqualTo(1);
    }

    @Test
    @DisplayName("PA-04 e DD-05: cycleDay informado é 400 no campo cycleDay, acumulado com date, sem consultar área nem bloqueio")
    void cycleDayInTheBodyIsRejectedAndAccumulatedWithDate() {
        UUID unknownArea = UUID.randomUUID();

        for (Object sent : new Object[] {1, 0, "abc", 2.5}) {
            assertThatThrownBy(() -> h.service.calculate(unknownArea, new CalculateWaterBalanceInput(null, sent)))
                    .isInstanceOf(ValidationFailedException.class)
                    .satisfies(e -> assertThat(((ValidationFailedException) e).getViolations())
                            .extracting(FieldViolation::field)
                            .containsExactlyInAnyOrder("date", "cycleDay"));
        }
        // com a data válida, só o cycleDay é recusado, e nada é gravado
        assertThatThrownBy(() -> h.service.calculate(h.areaId, new CalculateWaterBalanceInput(scenarioDate(1), 1)))
                .isInstanceOf(ValidationFailedException.class)
                .satisfies(e -> assertThat(((ValidationFailedException) e).getViolations())
                        .extracting(FieldViolation::field).containsExactly("cycleDay"));

        assertThat(h.lock.callCount()).isZero();
        assertThat(h.balances.count()).isZero();
    }

    @Test
    @DisplayName("Req 7.5: área inexistente é 404, antes do bloqueio e das pré-condições")
    void unknownAreaIsNotFoundBeforeLockOrPreconditions() {
        h.lock.setAvailable(false);

        assertThatThrownBy(() -> h.service.calculate(UUID.randomUUID(), request(1)))
                .isInstanceOf(EntityNotFoundException.class);

        assertThat(h.lock.callCount()).isZero();
    }

    @Test
    @DisplayName("Req 13.8: bloqueio indisponível é 409, antes de plano e pré-condições, sem gravar")
    void unavailableLockIsConflictBeforePlanAndPreconditions() {
        h.lock.setAvailable(false);
        h.weather.hide(scenarioDate(1));

        assertThatThrownBy(() -> h.calculateDay(1)).isInstanceOf(ConflictException.class);

        assertThat(h.lock.calls()).containsExactly(h.areaId);
        assertThat(h.balances.count()).isZero();
    }

    @Test
    @DisplayName("Ordem 400, 404, 409 e 422: cada etapa só é alcançada quando as anteriores passam")
    void checksRunInTheDocumentedOrder() {
        h.weather.hide(scenarioDate(1)); // 422 pendente em todos os casos abaixo
        UUID unknownArea = UUID.randomUUID();
        h.lock.setAvailable(false);

        // 400 antes de 404
        assertThatThrownBy(() -> h.service.calculate(unknownArea, new CalculateWaterBalanceInput(null, null)))
                .isInstanceOf(ValidationFailedException.class);
        // 404 antes de 409
        assertThatThrownBy(() -> h.service.calculate(unknownArea, request(1)))
                .isInstanceOf(EntityNotFoundException.class);
        // 409 antes de 422
        assertThatThrownBy(() -> h.calculateDay(1)).isInstanceOf(ConflictException.class);
        // 422 quando o bloqueio é obtido
        h.lock.setAvailable(true);
        assertThatThrownBy(() -> h.calculateDay(1)).isInstanceOf(PreconditionsNotMetException.class);
        assertThat(h.balances.count()).isZero();
    }

    // ------------------------------------------------------------ Plano (A-03)

    @Test
    @DisplayName("Req 7.6: área sem plano de manejo é 422, sem gravar")
    void areaWithoutPlanIsUnprocessable() {
        UUID otherArea = UUID.randomUUID();
        h.areas.save(TestData.area(otherArea, "Sem plano", "5.00"), TestUsers.USER.getId());

        assertThatThrownBy(() -> h.service.calculate(otherArea, request(1)))
                .isInstanceOf(BusinessRuleException.class)
                .isNotInstanceOf(PreconditionsNotMetException.class)
                .hasMessageContaining("plano");
        assertThat(h.balances.count()).isZero();
    }

    @Test
    @DisplayName("Fase 3: data anterior ao início do plano ativo é 422 (o 400 anterior ao primeiro plano deixou de existir)")
    void dateBeforeTheActivePlanIs422() {
        LocalDate before = TestData.SCENARIO_START.minusDays(1);
        assertThatThrownBy(() -> h.service.calculate(h.areaId, new CalculateWaterBalanceInput(before, null)))
                .isInstanceOf(BusinessRuleException.class)
                .isNotInstanceOf(PreconditionsNotMetException.class)
                .hasMessageContaining("fora do período do plano de manejo ativo");
        assertThat(h.balances.count()).isZero();
    }

    @Test
    @DisplayName("A-03: data posterior ao fim do plano, sem outro plano que a cubra, é 422")
    void dateNotCoveredByAnyPlanIsUnprocessable() {
        h.plan.close(scenarioDate(3));

        assertThatThrownBy(() -> h.calculateDay(5))
                .isInstanceOf(BusinessRuleException.class)
                .isNotInstanceOf(PreconditionsNotMetException.class)
                .hasMessageContaining(scenarioDate(5).toString());
        assertThat(h.balances.count()).isZero();
    }

    // ------------------------------------------------------------ Duplicidade e histórico

    @Test
    @DisplayName("Req 11.7 e Cenário D: calcular a mesma área e data duas vezes é 422 e mantém uma linha corrente")
    void duplicateDateIsRejectedAndKeepsTheCurrentRecord() {
        WaterBalanceOutput first = h.calculateDay(1);

        assertThatThrownBy(() -> h.calculateDay(1))
                .isInstanceOf(BusinessRuleException.class)
                .isNotInstanceOf(PreconditionsNotMetException.class)
                .hasMessageContaining(scenarioDate(1).toString());

        assertThat(h.balances.count()).isEqualTo(1);
        assertThat(h.current(1).id()).isEqualTo(first.id());
        assertThat(h.current(1).revision()).isEqualTo(1);
    }

    @Test
    @DisplayName("Req 11.7: a duplicidade é verificada antes das pré-condições de dados")
    void duplicateIsCheckedBeforeDataPreconditions() {
        h.calculateDay(1);
        h.weather.hide(scenarioDate(1));

        assertThatThrownBy(() -> h.calculateDay(1))
                .isInstanceOf(BusinessRuleException.class)
                .isNotInstanceOf(PreconditionsNotMetException.class);
    }

    @Test
    @DisplayName("Req 7.8 e Cenário D: dia 3 sem o dia 2 calculado é 422 com a primeira data sem cálculo")
    void gapInHistoryReportsTheFirstMissingDate() {
        h.calculateDay(1);

        assertThatThrownBy(() -> h.calculateDay(3))
                .isInstanceOf(BusinessRuleException.class)
                .isNotInstanceOf(PreconditionsNotMetException.class)
                .hasMessageContaining(scenarioDate(2).toString());

        assertThat(h.balances.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Req 8.4: sem nenhum dia anterior, a primeira data sem cálculo é o início do plano")
    void gapReportsThePlanStartWhenNothingWasCalculated() {
        assertThatThrownBy(() -> h.calculateDay(2))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining(scenarioDate(1).toString());
        assertThat(h.balances.count()).isZero();
    }

    @Test
    @DisplayName("Req 7.8: com os dias 1 e 2 calculados, o dia 4 aponta o dia 3 como primeira lacuna")
    void gapReportsTheFirstOfSeveralMissingDays() {
        h.calculateDays(2);

        assertThatThrownBy(() -> h.calculateDay(4))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining(scenarioDate(3).toString());
        assertThat(h.balances.count()).isEqualTo(2);
    }

    // ------------------------------------------------------------ Planos posteriores (DP-06)

    @Test
    @DisplayName("Cadeia por plano: o primeiro dia do segundo plano parte de CAD × F, sem usar o plano anterior")
    void secondPlanStartsANewChainFromCadTimesF() {
        h.calculateDays(3);
        var second = h.startSecondPlanAt(4);
        WaterBalanceOutput day4 = h.calculateDay(4);
        DailyWaterBalance stored = h.current(4);
        assertThat(stored.managementPlanId()).isEqualTo(second.getId());
        assertThat(stored.inputs().firstDayOfPlan()).isTrue();
        assertThat(stored.inputs().previousAfdFinal()).isNull();
        assertThat(stored.result().afdInitial()).isEqualByComparingTo("36"); // CAD × F, não a AFDf do dia 3 (23)
        // cycleDay = 1 do plano novo: Op1 = 36 − 5 = 31 < AFDi → AFDf = 31, DH = 5; TR = 4 exige
        // DH >= 12, então não recomenda, sem motivo. O LA anterior é zero no primeiro dia do turno.
        assertThat(stored.inputs().cycleContext().cycleDay().value()).isEqualTo(1);
        assertThat(stored.result().afdFinal()).isEqualByComparingTo("31");
        assertThat(stored.result().waterDeficit()).isEqualByComparingTo("5");
        assertThat(stored.result().recommended()).isFalse();
        assertThat(stored.result().noRecommendationReason()).isNull();
        assertThat(stored.result().appliedDepth()).isEqualByComparingTo("0");
        assertThat(stored.methodologyVersion()).isEqualTo("5.0");
        assertThat(day4.results().irrigationRecommended()).isFalse();
        // o dia 5 do segundo plano continua a cadeia do próprio plano
        h.calculateDay(5);
        assertThat(h.current(5).result().afdInitial()).isEqualByComparingTo(stored.result().afdFinal());
    }

    @Test
    @DisplayName("Cadeia por plano: o primeiro dia de cada plano é Primeiro_Dia_do_Plano, sem motivo de bloqueio")
    void firstDayOfEveryPlanIsFirstDayOfPlan() {
        h.calculateDays(3);
        h.startSecondPlanAt(4);
        h.calculateDay(4);
        assertThat(h.current(1).inputs().firstDayOfPlan()).isTrue();
        // DH 4 < 3 × TR (12): não recomenda, sem motivo — não há bloqueio de primeiro dia
        assertThat(h.current(1).result().recommended()).isFalse();
        assertThat(h.current(1).result().noRecommendationReason()).isNull();
        assertThat(h.current(4).inputs().firstDayOfPlan()).isTrue();
        assertThat(h.current(4).result().noRecommendationReason()).isNull();
    }

    @Test
    @DisplayName("Cadeia por plano: dias sem balanço entre os planos não são exigidos")
    void daysBetweenPlansAreNotRequired() {
        h.calculateDays(2);
        h.startSecondPlanAt(4); // o dia 3 não está coberto nem calculado
        h.calculateDay(4);
        assertThat(h.current(4).inputs().firstDayOfPlan()).isTrue();
        assertThat(h.balances.count()).isEqualTo(3);
    }

    @Test
    @DisplayName("Cadeia por plano: lacuna dentro do plano é 422 com a primeira data sem cálculo e o início do plano")
    void gapInsideThePlanReportsTheFirstMissingDateAndThePlanStart() {
        h.calculateDays(1);
        assertThatThrownBy(() -> h.calculateDay(3))
                .isInstanceOf(BusinessRuleException.class)
                .isNotInstanceOf(PreconditionsNotMetException.class)
                .hasMessageContaining(scenarioDate(2).toString())
                .hasMessageContaining("início do plano (" + scenarioDate(1) + ")");
        assertThat(h.balances.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Cadeia por plano: o segundo plano calcula o seu primeiro dia sem nenhum dia do primeiro plano")
    void secondPlanFirstDayNeedsNoHistory() {
        h.startSecondPlanAt(4);
        h.calculateDay(4);
        assertThat(h.balances.count()).isEqualTo(1);
        // o dia seguinte exige só o dia 4 (do próprio plano)
        h.calculateDay(5);
        assertThat(h.current(5).result().afdInitial()).isEqualByComparingTo(h.current(4).result().afdFinal());
    }

    @Test
    @DisplayName("Cadeia por plano: balanço do dia anterior de outro plano não serve de dia anterior (422)")
    void previousDayOfAnotherPlanIsAGap() {
        h.calculateDays(4);
        // plano inativo sobreposto passa a ser o ativo a partir do dia 4: o dia 4 já tem balanço de outro plano
        h.plan.deactivate();
        ManagementPlan overlapping = TestData.managementPlan(h.areaId, h.crop.getId(), h.soil.getId(),
                scenarioDate(4));
        h.plans.save(overlapping);
        assertThatThrownBy(() -> h.service.calculate(h.areaId, new CalculateWaterBalanceInput(scenarioDate(5), null)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining(scenarioDate(4).toString())
                .hasMessageContaining(overlapping.getId().toString());
    }

    @Test
    @DisplayName("Plano ativo: área sem plano ativo é 422 e planos inativos que cobrem a data são ignorados")
    void inactivePlansAreIgnored() {
        h.plan.deactivate();
        assertThatThrownBy(() -> h.service.calculate(h.areaId, new CalculateWaterBalanceInput(scenarioDate(1), null)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("não possui plano de manejo ativo");
        assertThat(h.balances.count()).isZero();
    }

    @Test
    @DisplayName("Plano ativo: data depois do fim do plano ativo é 422")
    void dateAfterTheActivePlanEndIs422() {
        h.plan.close(scenarioDate(2));
        assertThatThrownBy(() -> h.service.calculate(h.areaId, new CalculateWaterBalanceInput(scenarioDate(3), null)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("fora do período do plano de manejo ativo");
    }

    @Test
    @DisplayName("Req 11.6: pré-condições de dados são verificadas antes da lacuna de histórico")
    void dataPreconditionsComeBeforeTheHistoryGap() {
        h.weather.hide(scenarioDate(3));

        PreconditionsNotMetException e = preconditionsFailure(3);

        assertThat(codes(e)).containsExactly(Code.WEATHER_MISSING);
    }

    // ------------------------------------------------------------ Pré-condições de dados

    @Test
    @DisplayName("Req 11.1 e Cenário D: sem meteorologia é 422 WEATHER_MISSING com a data, nada persistido")
    void missingWeatherIsReportedAlone() {
        h.weather.hide(scenarioDate(1));

        PreconditionsNotMetException e = preconditionsFailure(1);

        assertThat(codes(e)).containsExactly(Code.WEATHER_MISSING);
        assertThat(e.getDate()).isEqualTo(scenarioDate(1));
        assertThat(e.getPreconditions().get(0).message()).contains(scenarioDate(1).toString());
        assertThat(h.balances.count()).isZero();
    }

    @Test
    @DisplayName("Req 11.2 e Cenário D: sem Irrigação Manual é 422 MANUAL_IRRIGATION_MISSING com a data")
    void missingManualIrrigationIsReportedAlone() {
        h.irrigation.hide(scenarioDate(1));

        PreconditionsNotMetException e = preconditionsFailure(1);

        assertThat(codes(e)).containsExactly(Code.MANUAL_IRRIGATION_MISSING);
        assertThat(e.getPreconditions().get(0).message()).contains(scenarioDate(1).toString());
        assertThat(h.balances.count()).isZero();
    }

    @Test
    @DisplayName("Req 11.2: Irrigação Manual com lâmina zero conta como presente")
    void zeroManualIrrigationCountsAsPresent() {
        assertThat(TestData.SCENARIO_A_MANUAL_IRRIGATION.get(0)).isEqualTo("0");

        WaterBalanceOutput out = h.calculateDay(1);

        assertThat(out.inputs().manualIrrigationMm()).isEqualByComparingTo("0");
        assertThat(h.balances.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Req 11.3 e Cenário D: solo sem CC e PMP gravimétricos lista os dois campos")
    void missingSoilFieldsAreListedByName() {
        h.replaceSoil(null, null, "1.2");

        PreconditionsNotMetException e = preconditionsFailure(1);

        assertThat(codes(e)).containsExactly(Code.SOIL_FIELDS_MISSING);
        assertThat(e.getPreconditions().get(0).fields())
                .containsExactly("fieldCapacityGravimetric", "permanentWiltingPointGravimetric");
        assertThat(h.balances.count()).isZero();
    }

    @Test
    @DisplayName("Req 11.4: cultura sem KC e sem Z lista os dois campos")
    void missingCropFieldsAreListedByName() {
        h.replaceCrop(null, null);

        PreconditionsNotMetException e = preconditionsFailure(1);

        assertThat(codes(e)).containsExactly(Code.CROP_FIELDS_MISSING);
        assertThat(e.getPreconditions().get(0).fields()).containsExactly("kc", "rootDepth");
        assertThat(h.balances.count()).isZero();
    }

    @Test
    @DisplayName("Req 11.4: cultura sem Z lista só rootDepth")
    void cropWithoutRootDepthListsOnlyThatField() {
        h.replaceCrop("0.8", null);

        PreconditionsNotMetException e = preconditionsFailure(1);

        assertThat(e.getPreconditions().get(0).fields()).containsExactly("rootDepth");
    }

    @Test
    @DisplayName("Req 11.5: as quatro pré-condições juntas viram uma única resposta, sem omissão nem repetição")
    void allPreconditionsAreAggregatedInOneFailure() {
        h.weather.hide(scenarioDate(1));
        h.irrigation.hide(scenarioDate(1));
        h.replaceSoil(null, null, "1.2");
        h.replaceCrop(null, null);

        PreconditionsNotMetException e = preconditionsFailure(1);

        assertThat(codes(e)).containsExactly(Code.WEATHER_MISSING, Code.MANUAL_IRRIGATION_MISSING,
                Code.SOIL_FIELDS_MISSING, Code.CROP_FIELDS_MISSING);
        assertThat(e.getPreconditions()).doesNotHaveDuplicates();
        assertThat(h.balances.count()).isZero();
    }

    @Test
    @DisplayName("Req 11.5: duas pré-condições (meteorologia e cultura) geram duas entradas")
    void twoPreconditionsGenerateTwoEntries() {
        h.weather.hide(scenarioDate(1));
        h.replaceCrop("0.8", null);

        PreconditionsNotMetException e = preconditionsFailure(1);

        assertThat(codes(e)).containsExactly(Code.WEATHER_MISSING, Code.CROP_FIELDS_MISSING);
    }

    // ------------------------------------------------------------ Persistência

    @Test
    @DisplayName("Req 7.2 e 12.5: falha na gravação propaga o erro e não deixa registro parcial")
    void persistenceFailureLeavesNothing() {
        h.balances.failOnInsertNumber(1);

        assertThatThrownBy(() -> h.calculateDay(1)).isInstanceOf(InjectedFailureException.class);

        assertThat(h.balances.count()).isZero();
    }

    @Test
    @DisplayName("Req 12.6 e Cenário D: F, solo e cultura alterados depois do cálculo não mudam o balanço gravado")
    void registrySnapshotIsNotAffectedByLaterChanges() {
        WaterBalanceOutput before = h.calculateDay(1);
        DailyWaterBalance stored = h.current(1);

        h.plan.updateParameters(new AvailabilityFactor(bd("0.90")), new SprinklerRate(bd("3")), h.plan.getMinIrrigationInterval(), SPRINKLER);
        h.replaceSoil("40", "10", "1.5");
        h.replaceCrop("1.2", "800");

        DailyWaterBalance after = h.current(1);
        assertThat(after).isEqualTo(stored);
        WaterBalanceOutput read = h.query.findByDate(h.areaId, scenarioDate(1));
        assertThat(read.inputs().fFactor()).isEqualByComparingTo("0.50");
        assertThat(read.inputs().sprinklerRateMmPerHour()).isEqualByComparingTo("6");
        assertThat(read.inputs().fieldCapacityPct()).isEqualByComparingTo("30");
        assertThat(read.inputs().kc()).isEqualByComparingTo("0.8");
        assertThat(read.results().afdInitialMm()).isEqualByComparingTo(before.results().afdInitialMm());
        assertThat(read.results().cadMm()).isEqualByComparingTo("72");
    }

    // ------------------------------------------------------------ Cenário A

    @Test
    @DisplayName("Cenário A: 7 dias pelo serviço, valores persistidos coincidem com a tabela sem arredondamento")
    void scenarioAFullThroughTheService() {
        // Plano com TR = 4: recomenda quando DH >= 3 × TR = 12, isto é, os dias 3 (13), 6 (12) e 7 (12).
        // O LA desses dias é IM + DH e alimenta o Op3 do dia seguinte; o dia 4 volta ao teto (Op2 = 36).
        boolean[] recommended = {false, false, true, false, false, true, true};
        String[] hoursAndMinutes = {"0:0", "0:0", "2:10", "0:0", "0:0", "2:0", "2:0"};
        String[] etc = {"4", "5", "6", "5", "8", "4", "12"};

        for (int day = 1; day <= 7; day++) {
            int i = day - 1;
            WaterBalanceOutput out = h.calculateDay(day);
            DailyWaterBalance stored = h.current(day);

            assertThat(out.id()).isEqualTo(stored.id());
            assertThat(stored.date()).isEqualTo(scenarioDate(day));
            assertThat(stored.inputs().cycleContext().cycleDay().value()).isEqualTo(day);
            assertThat(stored.inputs().cycleContext().minIrrigationInterval().value()).isEqualTo(4);
            assertThat(out.cycleDay()).isEqualTo(day);
            assertThat(stored.managementPlanId()).isEqualTo(h.plan.getId());
            assertThat(stored.cropId()).isEqualTo(h.crop.getId());
            assertThat(stored.soilProfileId()).isEqualTo(h.soil.getId());

            // valores persistidos, sem arredondamento
            assertThat(stored.result().cad()).isEqualByComparingTo("72");
            assertThat(stored.result().etc()).isEqualByComparingTo(etc[i]);
            assertThat(stored.result().afdInitial()).isEqualByComparingTo(TestData.SCENARIO_A_AFD_INITIAL.get(i));
            assertThat(stored.result().afdFinal()).isEqualByComparingTo(TestData.SCENARIO_A_AFD_FINAL.get(i));
            assertThat(stored.result().waterDeficit())
                    .isEqualByComparingTo(TestData.SCENARIO_A_WATER_DEFICIT.get(i));
            assertThat(stored.result().recommended()).isEqualTo(recommended[i]);
            BigDecimal expectedHours = recommended[i]
                    ? bd(TestData.SCENARIO_A_WATER_DEFICIT.get(i)).divide(bd("6"), 10, RoundingMode.HALF_EVEN)
                    : BigDecimal.ZERO;
            assertThat(stored.result().operatingTimeHours()).isEqualByComparingTo(expectedHours);
            assertThat(stored.result().noRecommendationReason()).isNull();
            assertThat(stored.result().appliedDepth())
                    .isEqualByComparingTo(TestData.SCENARIO_A_APPLIED_DEPTH.get(i));

            // controle
            assertThat(stored.revision()).isEqualTo(1);
            assertThat(stored.current()).isTrue();
            assertThat(stored.methodologyId()).isEqualTo(WaterBalanceCalculator.METHODOLOGY_ID);
            assertThat(stored.methodologyVersion()).isEqualTo(WaterBalanceCalculator.METHODOLOGY_VERSION);
            assertThat(stored.calculatedAt()).isEqualTo(TestData.fixedClock().instant());

            // entradas gravadas
            assertThat(stored.inputs().etp().value()).isEqualByComparingTo(TestData.SCENARIO_A_ETP.get(i));
            assertThat(stored.inputs().precipitation().value())
                    .isEqualByComparingTo(TestData.SCENARIO_A_PRECIPITATION.get(i));
            assertThat(stored.inputs().manualIrrigation().value())
                    .isEqualByComparingTo(TestData.SCENARIO_A_MANUAL_IRRIGATION.get(i));
            assertThat(stored.inputs().availabilityFactor().value()).isEqualByComparingTo("0.5");
            assertThat(stored.inputs().firstDayOfPlan()).isEqualTo(day == 1);

            // resposta (apresentação)
            String[] hm = hoursAndMinutes[i].split(":");
            assertThat(out.results().operatingTime().wholeHours()).isEqualTo(Integer.parseInt(hm[0]));
            assertThat(out.results().operatingTime().minutes()).isEqualTo(Integer.parseInt(hm[1]));
            assertThat(out.results().irrigationRecommended()).isEqualTo(recommended[i]);
            assertThat(out.results().waterDeficitMm())
                    .isEqualByComparingTo(TestData.SCENARIO_A_WATER_DEFICIT.get(i));
            assertThat(out.results().appliedDepthMm())
                    .isEqualByComparingTo(TestData.SCENARIO_A_APPLIED_DEPTH.get(i));
        }

        assertThat(h.balances.count()).isEqualTo(7);
        assertThat(h.balances.countCurrent()).isEqualTo(7);
        // pontos verificados do cenário
        assertThat(h.current(4).result().afdInitial()).isEqualByComparingTo("23"); // AFDf do dia 3, não CAD × F
        assertThat(h.current(1).result().waterDeficit()).isEqualByComparingTo("4"); // DH > 0, sem recomendação (4 < 12)
        assertThat(h.current(3).result().waterDeficit()).isEqualByComparingTo("13");
        assertThat(h.current(3).result().appliedDepth()).isEqualByComparingTo("18"); // IM 5 + DH 13
        assertThat(h.current(7).result().operatingTimeHours()).isEqualByComparingTo("2"); // 12 / 6
        assertThat(h.current(5).result().operatingTimeHours()).isEqualByComparingTo("0"); // DH 8 < 12
        // o LA do dia 3 recomposição de turno: o dia 4 volta ao teto de CAD × F
        assertThat(h.current(4).result().afdFinal()).isEqualByComparingTo("36");
    }

    // ------------------------------------------------------------ Cenário B

    @Test
    @DisplayName("Cenário B: F = 0,90; dia 1 chuvoso limita AFDf a AFDi e o dia 2 seca sem recomendação")
    void scenarioBKeepsAfdFinalAboveCad() {
        h = new WaterBalanceServiceHarness();
        h.registerBase();
        h.replacePlanWithFactor("0.90");
        h.setWeather(1, "5.00", "20");
        h.setWeather(2, "5.00", "0");
        h.irrigation.upsert(TestData.manualIrrigation(h.areaId, scenarioDate(1), "0"));
        h.irrigation.upsert(TestData.manualIrrigation(h.areaId, scenarioDate(2), "0"));

        WaterBalanceOutput day1 = h.calculateDay(1);
        WaterBalanceOutput day2 = h.calculateDay(2);

        DailyWaterBalance d1 = h.current(1);
        assertThat(d1.result().cad()).isEqualByComparingTo("72");
        assertThat(d1.result().afdInitial()).isEqualByComparingTo("64.8");
        // Op1 = 64,8 + 20 − 4 = 80,8 > AFDi: clamp do primeiro dia, AFDf = AFDi, DH = 0
        assertThat(d1.result().afdFinal()).isEqualByComparingTo("64.8");
        assertThat(d1.result().afdFinal()).isLessThan(d1.result().cad());
        assertThat(d1.result().waterDeficit()).isEqualByComparingTo("0");
        assertThat(d1.result().recommended()).isFalse();
        assertThat(day1.results().afdFinalMm()).isEqualByComparingTo("64.80");

        DailyWaterBalance d2 = h.current(2);
        assertThat(d2.result().afdInitial()).isEqualByComparingTo("64.8");
        // Op1 = 64,8 − 4 = 60,8; DH = 64,8 − 60,8 = 4 < 3 × TR (12): sem recomendação
        assertThat(d2.result().afdFinal()).isEqualByComparingTo("60.8");
        assertThat(d2.result().waterDeficit()).isEqualByComparingTo("4");
        assertThat(d2.result().recommended()).isFalse();
        assertThat(d2.result().noRecommendationReason()).isNull();
        assertThat(d2.result().appliedDepth()).isEqualByComparingTo("0");
        assertThat(d2.result().operatingTimeHours()).isEqualByComparingTo("0");
        assertThat(day2.results().operatingTime().hours()).isEqualByComparingTo("0");
        assertThat(day2.results().operatingTime().wholeHours()).isZero();
        assertThat(day2.results().operatingTime().minutes()).isZero();
    }

    // ------------------------------------------------------------ Sistema de irrigação do plano (pivô central)

    private static final PivotTimingCalculator PIVOT = new PivotTimingCalculator(PivotDepthTable.standard());

    /** Cenário A com o sistema e o TR do plano definidos antes do cálculo. */
    private static WaterBalanceServiceHarness scenario(int days, ManagementPlanIrrigationSystem system, int tr) {
        WaterBalanceServiceHarness harness = new WaterBalanceServiceHarness();
        harness.registerBase(system);
        harness.plan.updateParameters(harness.plan.getAvailabilityFactor(), harness.plan.getSprinklerRate(),
                new MinIrrigationInterval(tr), system);
        harness.seedScenarioDays(days);
        return harness;
    }

    /** Sobe o DH do dia 2 para 30 mm (ETc 26): com TR 8 recomenda e supera a lâmina máxima da tabela (22,0). */
    private static WaterBalanceServiceHarness reirrigationScenario(ManagementPlanIrrigationSystem system) {
        WaterBalanceServiceHarness harness = scenario(2, system, 8);
        harness.setWeather(2, "32.50", "0");
        return harness;
    }

    @Test
    @DisplayName("Req 4.1, 5.1 e 12.1: pivô central com configuração encontrada grava o tempo de volta e o sistema do plano")
    void centerPivotPlanRecordsTheLapTimeAndTheSystem() {
        WaterBalanceServiceHarness pivot = WaterBalanceServiceHarness.scenarioA(7, CENTER_PIVOT);
        WaterBalanceServiceHarness sprinkler = WaterBalanceServiceHarness.scenarioA(7, SPRINKLER);
        pivot.calculateDays(7);
        sprinkler.calculateDays(7);

        for (int day = 1; day <= 7; day++) {
            WaterBalanceResult p = pivot.current(day).result();
            WaterBalanceResult s = sprinkler.current(day).result();
            assertThat(p.irrigationSystem()).isEqualTo(CENTER_PIVOT);
            assertThat(pivot.current(day).methodologyVersion()).isEqualTo("5.0");
            // fórmulas do balanço inalteradas pelo sistema
            assertThat(p.etc()).isEqualByComparingTo(s.etc());
            assertThat(p.afdInitial()).isEqualByComparingTo(s.afdInitial());
            assertThat(p.afdFinal()).isEqualByComparingTo(s.afdFinal());
            assertThat(p.waterDeficit()).isEqualByComparingTo(s.waterDeficit());
            assertThat(p.appliedDepth()).isEqualByComparingTo(s.appliedDepth());
            assertThat(p.recommended()).isEqualTo(s.recommended());
            if (p.recommended()) {
                PivotTimingResult expected = PIVOT.select(p.waterDeficit());
                assertThat(expected.status()).isEqualTo(PivotTimingStatus.CONFIGURATION_FOUND);
                assertThat(p.pivotTiming()).isEqualTo(expected);
                assertThat(p.operatingTimeHours()).isEqualByComparingTo(expected.lapTimeHours());
            } else {
                assertThat(p.pivotTiming()).isNull();
                assertThat(p.operatingTimeHours()).isEqualByComparingTo("0");
            }
        }
        // o dia 3 (DH 13, LA 18) é recomendado; o dia 1 não é, e mesmo assim grava o sistema
        assertThat(pivot.current(3).result().recommended()).isTrue();
        assertThat(pivot.current(3).result().pivotTiming().status()).isEqualTo(PivotTimingStatus.CONFIGURATION_FOUND);
        assertThat(pivot.current(3).result().appliedDepth()).isEqualByComparingTo("18");
        assertThat(pivot.current(1).result().recommended()).isFalse();
        assertThat(pivot.current(1).result().pivotTiming()).isNull();
        assertThat(pivot.current(1).result().operatingTimeHours()).isEqualByComparingTo("0");
        assertThat(pivot.current(1).result().irrigationSystem()).isEqualTo(CENTER_PIVOT);
    }

    @Test
    @DisplayName("Req 5.2 e 5.3: REIRRIGATION_REQUIRED mantém DH, AFDf e LA e grava 74,40 h")
    void centerPivotReirrigationRequiredKeepsBalanceAndRecords74Point40Hours() {
        WaterBalanceServiceHarness pivot = reirrigationScenario(CENTER_PIVOT);
        WaterBalanceServiceHarness sprinkler = reirrigationScenario(SPRINKLER);
        pivot.calculateDays(2);
        sprinkler.calculateDays(2);

        WaterBalanceResult p = pivot.current(2).result();
        WaterBalanceResult s = sprinkler.current(2).result();
        assertThat(p.recommended()).isTrue();
        assertThat(p.waterDeficit()).isEqualByComparingTo("30");
        assertThat(p.afdFinal()).isEqualByComparingTo("6");
        assertThat(p.appliedDepth()).isEqualByComparingTo("30");
        assertThat(p.pivotTiming().status()).isEqualTo(PivotTimingStatus.REIRRIGATION_REQUIRED);
        assertThat(p.pivotTiming().speedPercent()).isEqualTo(10);
        assertThat(p.pivotTiming().depthMm()).isEqualByComparingTo("22.0");
        assertThat(p.operatingTimeHours()).isEqualByComparingTo("74.40");
        assertThat(p.irrigationSystem()).isEqualTo(CENTER_PIVOT);
        // mesmos DH, AFDf e LA do plano de aspersor, que divide o DH pela taxa
        assertThat(s.waterDeficit()).isEqualByComparingTo(p.waterDeficit());
        assertThat(s.afdFinal()).isEqualByComparingTo(p.afdFinal());
        assertThat(s.appliedDepth()).isEqualByComparingTo(p.appliedDepth());
        assertThat(s.operatingTimeHours()).isEqualByComparingTo("5");
        assertThat(s.pivotTiming()).isNull();
        assertThat(pivot.current(2).methodologyVersion()).isEqualTo("5.0");
    }

    @Test
    @DisplayName("Req 4.2, 4.3 e 12.2: plano SPRINKLER divide o DH pela taxa e grava SPRINKLER, inclusive em dia não recomendado")
    void sprinklerPlanDividesByTheRateAndRecordsTheSystem() {
        h.calculateDays(7);

        for (int day = 1; day <= 7; day++) {
            WaterBalanceResult r = h.current(day).result();
            assertThat(r.irrigationSystem()).isEqualTo(SPRINKLER);
            assertThat(r.pivotTiming()).isNull();
            assertThat(h.current(day).methodologyVersion()).isEqualTo("5.0");
            BigDecimal expected = r.recommended()
                    ? r.waterDeficit().divide(bd("6"), 10, RoundingMode.HALF_EVEN)
                    : BigDecimal.ZERO;
            assertThat(r.operatingTimeHours()).isEqualByComparingTo(expected);
        }
        assertThat(h.current(3).result().operatingTimeHours()).isEqualByComparingTo("2.1666666667");
        assertThat(h.current(1).result().recommended()).isFalse();
    }

    @Test
    @DisplayName("Req 4.9: o tipo de sistema da área (ausente ou qualquer valor) não muda o balanço do mesmo plano")
    void areaSystemTypeDoesNotChangeTheBalance() {
        for (ManagementPlanIrrigationSystem system : ManagementPlanIrrigationSystem.values()) {
            WaterBalanceServiceHarness baseline = WaterBalanceServiceHarness.scenarioA(7, system);
            baseline.calculateDays(7);
            List<IrrigationSystemType> types = new ArrayList<>(Arrays.asList(IrrigationSystemType.values()));
            types.add(null);
            for (IrrigationSystemType type : types) {
                WaterBalanceServiceHarness other = WaterBalanceServiceHarness.scenarioA(7, system);
                Area area = other.areas.findByIdAndOwner(other.areaId, TestUsers.USER.getId()).orElseThrow();
                area.update(area.getName(), area.getAreaHectares(), area.getGeographicLocation(),
                        area.getGeneralCharacteristics(), type, area.getSystemFlowRate(),
                        area.getIrrigationEfficiency());
                other.areas.save(area, TestUsers.USER.getId());
                other.calculateDays(7);
                for (int day = 1; day <= 7; day++) {
                    assertThat(other.current(day).result())
                            .as("plano %s, área %s, dia %d", system, type, day)
                            .isEqualTo(baseline.current(day).result());
                }
            }
        }
    }

    /** Repositório de áreas que conta as chamadas a {@code findById}. */
    private static final class CountingAreaRepository extends InMemoryAreaRepository {
        int findByIdCalls;

        CountingAreaRepository(InMemoryRecommendationRepository recommendations) {
            super(recommendations);
        }

        @Override
        public Optional<Area> findByIdAndOwner(UUID id, UUID ownerId) {
            findByIdCalls++;
            return super.findByIdAndOwner(id, ownerId);
        }
    }

    private WaterBalanceService serviceWith(CountingAreaRepository areas) {
        return new WaterBalanceService(areas, h.plans, h.soils, h.crops, h.weather, h.irrigation, h.balances,
                h.lock, TestData.fixedClock(), TestUsers.currentUser());
    }

    @Test
    @DisplayName("Req 4.9: calcular e reprocessar não leem a Area (só existsById)")
    void calculateAndReprocessNeverReadTheArea() {
        h = WaterBalanceServiceHarness.scenarioA(3, CENTER_PIVOT);
        CountingAreaRepository counting = new CountingAreaRepository(h.recommendations);
        counting.save(h.areas.findByIdAndOwner(h.areaId, TestUsers.USER.getId()).orElseThrow(), TestUsers.USER.getId());
        WaterBalanceService service = serviceWith(counting);

        for (int d = 1; d <= 3; d++) {
            service.calculate(h.areaId, request(d));
        }
        h.balances.atomically(() -> service.reprocess(h.areaId,
                new com.irrigation.application.dto.ReprocessWaterBalanceInput(scenarioDate(1))));

        assertThat(counting.findByIdCalls).isZero();
        assertThat(h.current(1).revision()).isEqualTo(2);
        assertThat(h.current(3).result().irrigationSystem()).isEqualTo(CENTER_PIVOT);
    }

    @Test
    @DisplayName("Req 4.9: área inexistente em plano de pivô é 404 na mesma ordem (400, 404, 409, 422), sem ler a Area")
    void unknownAreaWithPivotPlanKeepsTheCheckOrder() {
        h = WaterBalanceServiceHarness.scenarioA(1, CENTER_PIVOT);
        CountingAreaRepository empty = new CountingAreaRepository(h.recommendations);
        WaterBalanceService service = serviceWith(empty);
        h.lock.setAvailable(false);

        assertThatThrownBy(() -> service.calculate(h.areaId, new CalculateWaterBalanceInput(null, null)))
                .isInstanceOf(ValidationFailedException.class);
        assertThatThrownBy(() -> service.calculate(h.areaId, request(1)))
                .isInstanceOf(EntityNotFoundException.class);
        assertThatThrownBy(() -> service.reprocess(h.areaId,
                new com.irrigation.application.dto.ReprocessWaterBalanceInput(scenarioDate(1))))
                .isInstanceOf(EntityNotFoundException.class);

        assertThat(empty.findByIdCalls).isZero();
        assertThat(h.lock.callCount()).isZero();
        assertThat(h.balances.count()).isZero();
    }
}
