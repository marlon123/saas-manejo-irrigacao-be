package com.irrigation.application.service;

import com.irrigation.application.dto.CalculateWaterBalanceInput;
import com.irrigation.application.dto.ReprocessWaterBalanceInput;
import com.irrigation.application.validation.FieldViolation;
import com.irrigation.application.validation.ValidationFailedException;
import com.irrigation.domain.model.Area;
import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.domain.model.ManagementPlan;
import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.BulkDensity;
import com.irrigation.domain.model.valueobjects.GravimetricWaterContent;
import com.irrigation.domain.model.valueobjects.Kc;
import com.irrigation.domain.model.valueobjects.RootDepth;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.domain.model.Crop;
import com.irrigation.domain.model.SoilProfile;
import com.irrigation.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.irrigation.support.TestData.bd;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.assertj.core.api.SoftAssertions;

/**
 * Teste exploratório da condição do defeito da regra do intervalo mínimo de rega (TR), tarefa 2 do
 * {@code tasks.md} da spec {@code water-balance-tr-interval-rule}.
 *
 * <p><b>Property 1: Bug Condition.</b> Afirma os valores <i>esperados</i> do anexo (seção 3) sobre o código
 * <b>ainda não corrigido</b>, e por isso DEVE FALHAR até a correção (reativado na tarefa 4.6).
 *
 * <p>Dados comuns (anexo, seção 3): CC = 30 %, PMP = 20 %, D = 1,00, Z = 400 mm (CAD = 40 mm), F = 0,50
 * (CAD × F = 20 mm), KC = 1,0, ETP = 8 mm (ETc = 8 mm), P = 0, taxa de 5 mm/h, plano começando em
 * 15/04/2026 e primeiro da área. O TR = 4 só existe nos valores esperados, porque o plano atual não tem o campo.
 * O cliente envia {@code cycleDay = data − 15/04 + 1} na API atual.
 *
 * <p><b>Caso 7 (TR = 1 e TR = 10 no plano)</b> entrou na tarefa 4.6, depois que {@code ManagementPlan}
 * ganhou o campo TR (antes não compilava, evidência por inspeção da causa 1). Desde a 4.6 a classe é teste
 * de regressão permanente.
 *
 * <p>Nomes vigentes: o DH ainda é {@code idealIrrigation} e o IM ainda é {@code appliedIrrigation}. O acesso a
 * ambos fica isolado em {@link #deficitOf} e {@link #setManualIrrigation}, para a Fase 9 renomear um ponto só.
 */

class WaterBalanceTrIntervalBugConditionTest {

    private static final LocalDate PLAN_START = LocalDate.of(2026, 4, 15);
    private static final String MIN_INTERVAL = "MIN_IRRIGATION_INTERVAL_NOT_REACHED";
    private static final String FIRST_DAY = "FIRST_DAY_OF_FIRST_CYCLE";

    private WaterBalanceServiceHarness h;

    @BeforeEach
    void setUp() {
        h = new WaterBalanceServiceHarness();
        Area area = TestData.area();
        h.areas.save(area);
        h.areaId = area.getId();
        h.soil = new SoilProfile(UUID.randomUUID(), "Solo do anexo", null, null,
                new GravimetricWaterContent(bd("30")), new GravimetricWaterContent(bd("20")),
                new BulkDensity(bd("1.0")), null, null, null, null, null, null);
        h.soils.save(h.soil);
        h.crop = new Crop(UUID.randomUUID(), "Cultura do anexo", null, 120, List.of(),
                new Kc(bd("1.0")), new RootDepth(bd("400")));
        h.crops.save(h.crop);
        h.plan = new ManagementPlan(UUID.randomUUID(), h.areaId, h.crop.getId(), h.soil.getId(), PLAN_START,
                new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("5")), new MinIrrigationInterval(4));
        h.plans.save(h.plan);
        // meteorologia e IM = 0 de 15/04 a 30/04 (ETP 8, P 0)
        for (int d = 15; d <= 30; d++) {
            h.weather.upsert(TestData.dailyWeather(h.areaId, day(d), "8", "0"));
            setManualIrrigation(day(d), "0");
        }
    }

    // ------------------------------------------------------------ Casos

    @Test
    @DisplayName("Caso 1 (critério 3.0 e cenário 3.1): 16 a 18/04 bloqueados, 19/04 recomenda (15 + 4), 23/04 recomenda de novo")
    void case1IntervalBlocksUntilTrDaysAfterReference() {
        calculateRange(15, 23);

        SoftAssertions.assertSoftly(s -> {
            for (int d : new int[]{16, 17, 18, 20, 21, 22}) {
                s.assertThat(recommendedOf(d)).as("recomendado em %02d/04", d).isFalse();
                s.assertThat(reasonOf(d)).as("motivo em %02d/04", d).isEqualTo(MIN_INTERVAL);
                s.assertThat(operatingTimeOf(d)).as("Operating_Time em %02d/04", d).isEqualByComparingTo("0");
            }
            s.assertThat(reasonOf(15)).as("motivo em 15/04").isEqualTo(FIRST_DAY);
            s.assertThat(recommendedOf(15)).as("recomendado em 15/04").isFalse();

            s.assertThat(recommendedOf(19)).as("recomendado em 19/04").isTrue();
            s.assertThat(reasonOf(19)).as("motivo em 19/04").isNull();
            s.assertThat(deficitOf(19)).as("DH em 19/04").isEqualByComparingTo("40");
            s.assertThat(operatingTimeOf(19)).as("Operating_Time em 19/04").isEqualByComparingTo("8.0000000000");

            s.assertThat(recommendedOf(23)).as("recomendado em 23/04").isTrue();
            s.assertThat(deficitOf(23)).as("DH em 23/04").isEqualByComparingTo("72");
            s.assertThat(operatingTimeOf(23)).as("Operating_Time em 23/04").isEqualByComparingTo("14.4000000000");
        });
    }

    @Test
    @DisplayName("Caso 2 (fórmula de DH, cenário 3.1): DH = CAD × F − AFDf a partir do cycleDay 2")
    void case2DeficitFormulaFromSecondDay() {
        calculateRange(15, 19);

        SoftAssertions.assertSoftly(s -> {
            s.assertThat(deficitOf(15)).as("DH em 15/04 (cycleDay 1, AFDi − AFDf)").isEqualByComparingTo("8");
            s.assertThat(deficitOf(16)).as("DH em 16/04").isEqualByComparingTo("16");
            s.assertThat(deficitOf(17)).as("DH em 17/04").isEqualByComparingTo("24");
            s.assertThat(deficitOf(18)).as("DH em 18/04").isEqualByComparingTo("32");
            s.assertThat(deficitOf(19)).as("DH em 19/04").isEqualByComparingTo("40");
        });
    }

    @Test
    @DisplayName("Caso 3 (cenário 3.2, PA-19): IM = 40 em 19/04 não é referência; 20/04 recomenda e 24/04 recomenda")
    void case3ManualIrrigationIsNotAReference() {
        setManualIrrigation(day(19), "40");
        calculateRange(15, 24);

        SoftAssertions.assertSoftly(s -> {
            s.assertThat(afdFinalOf(19)).as("AFDf em 19/04").isEqualByComparingTo("20");
            s.assertThat(deficitOf(19)).as("DH em 19/04").isEqualByComparingTo("0");
            s.assertThat(recommendedOf(19)).as("recomendado em 19/04").isFalse();
            s.assertThat(reasonOf(19)).as("motivo em 19/04").isNull();

            s.assertThat(recommendedOf(20)).as("recomendado em 20/04").isTrue();
            s.assertThat(deficitOf(20)).as("DH em 20/04").isEqualByComparingTo("8");
            s.assertThat(operatingTimeOf(20)).as("Operating_Time em 20/04").isEqualByComparingTo("1.6000000000");

            for (int d : new int[]{21, 22, 23}) {
                s.assertThat(recommendedOf(d)).as("recomendado em %02d/04", d).isFalse();
                s.assertThat(reasonOf(d)).as("motivo em %02d/04", d).isEqualTo(MIN_INTERVAL);
            }
            s.assertThat(recommendedOf(24)).as("recomendado em 24/04").isTrue();
            s.assertThat(deficitOf(24)).as("DH em 24/04").isEqualByComparingTo("40");
            s.assertThat(operatingTimeOf(24)).as("Operating_Time em 24/04").isEqualByComparingTo("8.0000000000");
        });
    }

    @Test
    @DisplayName("Caso 4 (cenário 3.3): troca de plano reinicia cycleDay e a referência; plano B (TR = 2) recomenda só em 28/04")
    void case4PlanSwitchRestartsCycleAndReference() {
        // Plano A: 15 a 25/04. Plano B: a partir de 26/04 (mesma cultura e solo, F = 0,50, 5 mm/h).
        h.plan.close(day(25));
        h.plans.save(new ManagementPlan(UUID.randomUUID(), h.areaId, h.crop.getId(), h.soil.getId(), day(26),
                new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("5")), new MinIrrigationInterval(2)));

        // O cycleDay é derivado do plano de cada dia (não é enviado).
        calculateRange(15, 28);

        SoftAssertions.assertSoftly(s -> {
            s.assertThat(cycleDayOf(26)).as("cycleDay em 26/04").isEqualTo(1);
            s.assertThat(afdInitialOf(26)).as("AFDi em 26/04 = AFDf de 25/04").isEqualByComparingTo(afdFinalOf(25));
            s.assertThat(recommendedOf(26)).as("recomendado em 26/04").isFalse();
            s.assertThat(reasonOf(26)).as("motivo em 26/04").isEqualTo(MIN_INTERVAL);

            s.assertThat(cycleDayOf(27)).as("cycleDay em 27/04").isEqualTo(2);
            s.assertThat(recommendedOf(27)).as("recomendado em 27/04").isFalse();
            s.assertThat(reasonOf(27)).as("motivo em 27/04").isEqualTo(MIN_INTERVAL);

            s.assertThat(cycleDayOf(28)).as("cycleDay em 28/04").isEqualTo(3);
            s.assertThat(recommendedOf(28)).as("recomendado em 28/04 (referência 26/04, TR = 2)").isTrue();
        });
    }

    @Test
    @DisplayName("Caso 5: cycleDay incompatível com o plano (cycleDay = 1 em 17/04) deve ser rejeitado com violação em cycleDay")
    void case5ClientSuppliedCycleDayIsRejected() {
        calculateRange(15, 16);

        // Nível de serviço: a API atual aceita e grava o valor sem conferir; a corrigida recusa (400, campo cycleDay).
        assertThatThrownBy(() -> h.service.calculate(h.areaId, new CalculateWaterBalanceInput(day(17), 1)))
                .isInstanceOfSatisfying(ValidationFailedException.class, e -> assertThat(e.getViolations())
                        .extracting(FieldViolation::field).contains("cycleDay"));
    }

    @Test
    @DisplayName("Caso 6 (cenário 3.4): corrigir o IM de 19/04 para 40 e reprocessar propaga a cascata de referências")
    void case6ReprocessCascadesReferenceChanges() {
        calculateRange(15, 24);
        setManualIrrigation(day(19), "40");

        h.balances.atomically(() -> h.service.reprocess(h.areaId, new ReprocessWaterBalanceInput(day(19))));

        SoftAssertions.assertSoftly(s -> {
            s.assertThat(revisionOf(19)).as("revisão em 19/04").isEqualTo(2);
            s.assertThat(deficitOf(19)).as("DH em 19/04").isEqualByComparingTo("0");
            s.assertThat(recommendedOf(19)).as("recomendado em 19/04").isFalse();

            s.assertThat(recommendedOf(20)).as("recomendado em 20/04 (referência 15/04)").isTrue();
            for (int d : new int[]{21, 22, 23}) {
                s.assertThat(recommendedOf(d)).as("recomendado em %02d/04 (referência 20/04)", d).isFalse();
                s.assertThat(reasonOf(d)).as("motivo em %02d/04", d).isEqualTo(MIN_INTERVAL);
            }
            s.assertThat(recommendedOf(24)).as("recomendado em 24/04").isTrue();
            s.assertThat(deficitOf(24)).as("DH em 24/04").isEqualByComparingTo("40");
            s.assertThat(methodologyVersionOf(24)).as("versão da metodologia").isEqualTo("2.0");
        });
    }

    @Test
    @DisplayName("Caso 7: TR = 1 recomenda todo dia com DH > 0 a partir de 16/04; TR = 10 só recomenda em 25/04 (15 + 10)")
    void case7BoundaryTrValues() {
        // TR = 1: com IM = 0 a referência anda um dia por vez e todo dia com DH > 0 recomenda.
        h.plan.updateParameters(new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("5")),
                new MinIrrigationInterval(1));
        h.plans.save(h.plan);
        calculateRange(15, 18);

        SoftAssertions.assertSoftly(s -> {
            s.assertThat(recommendedOf(15)).as("TR = 1: recomendado em 15/04").isFalse();
            s.assertThat(reasonOf(15)).as("TR = 1: motivo em 15/04").isEqualTo(FIRST_DAY);
            for (int d : new int[]{16, 17, 18}) {
                s.assertThat(recommendedOf(d)).as("TR = 1: recomendado em %02d/04", d).isTrue();
                s.assertThat(reasonOf(d)).as("TR = 1: motivo em %02d/04", d).isNull();
                s.assertThat(deficitOf(d)).as("TR = 1: DH em %02d/04", d).isEqualByComparingTo(String.valueOf(8 * (d - 14)));
            }
        });

        // TR = 10: balanços novos em outra área não são necessários; recalcula-se com um plano novo e limpo.
        WaterBalanceServiceHarness h10 = new WaterBalanceServiceHarness();
        Area area = TestData.area();
        h10.areas.save(area);
        h10.areaId = area.getId();
        h10.soil = h.soil;
        h10.soils.save(h10.soil);
        h10.crop = h.crop;
        h10.crops.save(h10.crop);
        h10.plan = new ManagementPlan(UUID.randomUUID(), h10.areaId, h10.crop.getId(), h10.soil.getId(), PLAN_START,
                new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("5")), new MinIrrigationInterval(10));
        h10.plans.save(h10.plan);
        for (int d = 15; d <= 30; d++) {
            h10.weather.upsert(TestData.dailyWeather(h10.areaId, day(d), "8", "0"));
            h10.irrigation.upsert(TestData.appliedIrrigation(h10.areaId, day(d), "0"));
        }
        for (int d = 15; d <= 25; d++) {
            h10.service.calculate(h10.areaId, new CalculateWaterBalanceInput(day(d), null));
        }

        SoftAssertions.assertSoftly(s -> {
            for (int d = 16; d <= 24; d++) {
                var r = h10.balances.findCurrent(h10.areaId, day(d)).orElseThrow().result();
                s.assertThat(r.recommended()).as("TR = 10: recomendado em %02d/04", d).isFalse();
                s.assertThat(r.noRecommendationReason()).as("TR = 10: motivo em %02d/04", d)
                        .isEqualTo(com.irrigation.domain.waterbalance.NoRecommendationReason.MIN_IRRIGATION_INTERVAL_NOT_REACHED);
            }
            var r25 = h10.balances.findCurrent(h10.areaId, day(25)).orElseThrow().result();
            s.assertThat(r25.recommended()).as("TR = 10: recomendado em 25/04").isTrue();
            s.assertThat(r25.idealIrrigation()).as("TR = 10: DH em 25/04").isEqualByComparingTo("88");
        });
    }

    // ------------------------------------------------------------ Auxiliares (isolam os nomes vigentes)

    private static LocalDate day(int dayOfApril) {
        return LocalDate.of(2026, 4, dayOfApril);
    }

    /** IM do dia (nome vigente: Irrigação Aplicada). Único ponto do teste que cita o agregado antigo. */
    private void setManualIrrigation(LocalDate date, String mm) {
        h.irrigation.upsert(TestData.appliedIrrigation(h.areaId, date, mm));
    }

    /** DH do dia (nome vigente: {@code idealIrrigation}). Único ponto do teste que cita o componente antigo. */
    private java.math.BigDecimal deficitOf(int dayOfApril) {
        return stored(dayOfApril).result().idealIrrigation();
    }

    /** Calcula os dias em ordem, sem enviar {@code cycleDay} (derivado do plano). */
    private void calculateRange(int fromDay, int toDay) {
        for (int d = fromDay; d <= toDay; d++) {
            h.service.calculate(h.areaId, new CalculateWaterBalanceInput(day(d), null));
        }
    }

    private DailyWaterBalance stored(int dayOfApril) {
        return h.balances.findCurrent(h.areaId, day(dayOfApril)).orElseThrow();
    }

    private boolean recommendedOf(int d) {
        return stored(d).result().recommended();
    }

    /** Nome do motivo (por texto, porque a constante nova ainda não existe no enum atual). */
    private String reasonOf(int d) {
        var reason = stored(d).result().noRecommendationReason();
        return reason == null ? null : reason.name();
    }

    private java.math.BigDecimal operatingTimeOf(int d) {
        return stored(d).result().operatingTimeHours();
    }

    private java.math.BigDecimal afdInitialOf(int d) {
        return stored(d).result().afdInitial();
    }

    private java.math.BigDecimal afdFinalOf(int d) {
        return stored(d).result().afdFinal();
    }

    private int cycleDayOf(int d) {
        return stored(d).inputs().cycleContext().cycleDay().value();
    }

    private int revisionOf(int d) {
        return stored(d).revision();
    }

    private String methodologyVersionOf(int d) {
        return stored(d).methodologyVersion();
    }
}
