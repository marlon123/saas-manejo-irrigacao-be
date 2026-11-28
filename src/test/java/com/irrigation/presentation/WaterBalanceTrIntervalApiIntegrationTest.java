package com.irrigation.presentation;

import com.irrigation.support.PostgresIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regra do intervalo mínimo de rega (TR) ponta a ponta: API real sobre o PostgreSQL real (tarefa 4.5 da spec
 * water-balance-tr-interval-rule). Cobre o critério 3.0 e os cenários 3.1 a 3.4 do anexo, o balanço legado
 * (formato V6) como referência e pela API, TR = 1 e TR = 10, a edição do TR com balanços gravados, a ordem das
 * verificações e a imutabilidade depois da V7.
 *
 * <p>Dados comuns do anexo: CC = 30 %, PMP = 20 %, D = 1,00, Z = 400 mm (CAD = 40 mm), F = 0,50
 * (CAD × F = 20 mm), KC = 1,0, ETP = 8 mm (ETc = 8 mm), P = 0, taxa de 5 mm/h e plano começando em 15/04/2026.
 * Os valores esperados são os literais das tabelas do anexo, não uma fórmula reescrita no teste.
 *
 * <p>O IM entra pela rota e pelo campo vigentes e o DH é lido pelas constantes abaixo; na Fase 9 mudam só
 * estas constantes.
 */
class WaterBalanceTrIntervalApiIntegrationTest extends PostgresIntegrationTest {

    // Nomes vigentes (renomeados na Fase 9): rota e campo do IM, caminho JSON e coluna do DH.
    private static final String IM_ROUTE = "/applied-irrigation";
    private static final String IM_FIELD = "appliedIrrigationMm";
    private static final String DH_JSON_PATH = "$.results.idealIrrigationMm";
    private static final String DH_COLUMN = "ideal_irrigation_mm";

    private static final LocalDate APR_15 = LocalDate.of(2026, 4, 15);
    private static final String BLOCKED = "MIN_IRRIGATION_INTERVAL_NOT_REACHED";
    private static final String FIRST_DAY = "FIRST_DAY_OF_FIRST_CYCLE";

    @Autowired
    MockMvc mvc;

    /** Valores esperados de um dia (as tabelas do anexo). {@code hours} nulo significa sem recomendação. */
    private record Day(int cycleDay, int daysSinceReference, String afdi, String afdf, String deficit,
                       String reason, String hours) {
        boolean recommended() {
            return hours != null;
        }
    }

    private record Setup(UUID areaId, UUID cropId, UUID soilId, UUID planId) {
    }

    // Cenário 3.1 (TR = 4, IM = 0), 15/04 a 23/04.
    private static final List<Day> SCENARIO_3_1 = List.of(
            new Day(1, 0, "20", "12", "8", FIRST_DAY, null),
            new Day(2, 1, "12", "4", "16", BLOCKED, null),
            new Day(3, 2, "4", "-4", "24", BLOCKED, null),
            new Day(4, 3, "-4", "-12", "32", BLOCKED, null),
            new Day(5, 4, "-12", "-20", "40", null, "8.0000000000"),
            new Day(6, 1, "-20", "-28", "48", BLOCKED, null),
            new Day(7, 2, "-28", "-36", "56", BLOCKED, null),
            new Day(8, 3, "-36", "-44", "64", BLOCKED, null),
            new Day(9, 4, "-44", "-52", "72", null, "14.4000000000"));

    // Cenário 3.2 (TR = 4, IM = 40 em 19/04): os quatro primeiros dias são os do 3.1.
    private static final List<Day> SCENARIO_3_2 = List.of(
            SCENARIO_3_1.get(0), SCENARIO_3_1.get(1), SCENARIO_3_1.get(2), SCENARIO_3_1.get(3),
            new Day(5, 4, "-12", "20", "0", null, null),
            new Day(6, 5, "20", "12", "8", null, "1.6000000000"),
            new Day(7, 1, "12", "4", "16", BLOCKED, null),
            new Day(8, 2, "4", "-4", "24", BLOCKED, null),
            new Day(9, 3, "-4", "-12", "32", BLOCKED, null),
            new Day(10, 4, "-12", "-20", "40", null, "8.0000000000"));

    // ---------------------------------------------------------------- critério 3.0 e cenário 3.1

    @Test
    void scenario31WithTr4BlocksUntilApril19ThenApril23() throws Exception {
        Setup s = setUp("Cenário 3.1", 4);
        for (int i = 0; i < SCENARIO_3_1.size(); i++) {
            registerDay(s.areaId(), APR_15.plusDays(i), "0");
        }

        for (int i = 0; i < SCENARIO_3_1.size(); i++) {
            calculateAndCheck(s, APR_15.plusDays(i), 4, SCENARIO_3_1.get(i));
        }

        // critério 3.0: a primeira recomendação é 15 + 4 = 19/04; as seguintes só a partir de 19 + 4 = 23/04
        assertThat(recommendedDates(s.areaId())).containsExactly(LocalDate.of(2026, 4, 19), LocalDate.of(2026, 4, 23));
    }

    // ---------------------------------------------------------------- cenário 3.2

    @Test
    void scenario32ManualIrrigationIsNotAReferenceButSumsIntoAfdFinal() throws Exception {
        Setup s = setUp("Cenário 3.2", 4);
        for (int i = 0; i < SCENARIO_3_2.size(); i++) {
            registerDay(s.areaId(), APR_15.plusDays(i), i == 4 ? "40" : "0");
        }

        for (int i = 0; i < SCENARIO_3_2.size(); i++) {
            calculateAndCheck(s, APR_15.plusDays(i), 4, SCENARIO_3_2.get(i));
        }

        // 20/04 usa 15/04 como referência (5 dias), não o IM de 19/04; 24/04 usa 20/04
        assertThat(recommendedDates(s.areaId())).containsExactly(LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 24));
    }

    // ---------------------------------------------------------------- cenário 3.3

    @Test
    void scenario33PlanSwitchRestartsTheCycleKeepsAfdAndIgnoresPreviousPlanRecommendations() throws Exception {
        Setup a = setUp("Cenário 3.3", 4, LocalDate.of(2026, 4, 25));
        UUID planB = createPlan(a.areaId(), a.cropId(), a.soilId(), LocalDate.of(2026, 4, 26), null, 2);
        for (int i = 0; i < 14; i++) { // 15/04 a 28/04
            registerDay(a.areaId(), APR_15.plusDays(i), "0");
        }

        // plano A: 15 a 25/04, mesmas recomendações do 3.1 (19 e 23/04) e 25/04 bloqueado (2 dias desde 23/04)
        for (int i = 0; i < 11; i++) {
            String json = calculate(a.areaId(), APR_15.plusDays(i));
            assertThat((Integer) JsonPath.read(json, "$.cycleDay")).isEqualTo(i + 1);
            assertThat((Integer) JsonPath.read(json, "$.inputs.minIrrigationIntervalDays")).isEqualTo(4);
        }
        assertThat(recommendedDates(a.areaId())).containsExactly(LocalDate.of(2026, 4, 19), LocalDate.of(2026, 4, 23));
        assertThat(persisted(a.areaId(), LocalDate.of(2026, 4, 25)).get("days_since_reference")).isEqualTo(2);

        // plano B, TR = 2: 26/04 reinicia (cycleDay 1, referência no próprio dia, AFDi = AFDf de 25/04)
        Setup b = new Setup(a.areaId(), a.cropId(), a.soilId(), planB);
        calculateAndCheck(b, LocalDate.of(2026, 4, 26), 2, new Day(1, 0, "-68", "-76", "8", BLOCKED, null));
        // 27/04: 23/04 (plano A) não conta; 1 dia desde o início do plano B, ainda bloqueado
        calculateAndCheck(b, LocalDate.of(2026, 4, 27), 2, new Day(2, 1, "-76", "-84", "104", BLOCKED, null));
        // 28/04: 2 dias desde o início do plano B, já recomenda (112 / 5 = 22,4 h)
        calculateAndCheck(b, LocalDate.of(2026, 4, 28), 2, new Day(3, 2, "-84", "-92", "112", null, "22.4000000000"));

        for (int day = 26; day <= 28; day++) {
            assertThat(persisted(a.areaId(), LocalDate.of(2026, 4, day)).get("management_plan_id")).isEqualTo(planB);
        }
        assertThat(persisted(a.areaId(), LocalDate.of(2026, 4, 25)).get("management_plan_id")).isEqualTo(a.planId());
    }

    // ---------------------------------------------------------------- cenário 3.4

    @Test
    void scenario34ReprocessCascadeEqualsCalculatingTheNewChainInSequence() throws Exception {
        // cadeia gravada do 3.1 até 24/04 (24/04: 1 dia desde 23/04, bloqueado)
        Setup s = setUp("Cenário 3.4", 4);
        for (int i = 0; i < 10; i++) {
            registerDay(s.areaId(), APR_15.plusDays(i), "0");
            calculate(s.areaId(), APR_15.plusDays(i));
        }
        assertThat(recommendedDates(s.areaId())).containsExactly(LocalDate.of(2026, 4, 19), LocalDate.of(2026, 4, 23));
        List<Map<String, Object>> daysBefore = rowsUntil(s.areaId(), LocalDate.of(2026, 4, 18));

        // o IM de 19/04 passa de 0 para 40 e o reprocessamento parte de 19/04
        registerManualIrrigation(s.areaId(), LocalDate.of(2026, 4, 19), "40");
        MvcResult result = reprocess(s.areaId(), LocalDate.of(2026, 4, 19)).andExpect(status().isOk()).andReturn();
        String json = result.getResponse().getContentAsString();

        assertThat((Integer) JsonPath.read(json, "$.length()")).isEqualTo(6); // 19 a 24/04
        for (int i = 0; i < 6; i++) {
            assertThat((String) JsonPath.read(json, "$[" + i + "].date")).isEqualTo(APR_15.plusDays(4 + i).toString());
            assertThat((Integer) JsonPath.read(json, "$[" + i + "].control.revision")).isEqualTo(2);
            assertThat((String) JsonPath.read(json, "$[" + i + "].control.methodologyVersion")).isEqualTo("2.0");
        }
        // 15 a 18/04 inalterados (mesmas linhas, revisão 1 corrente)
        assertThat(rowsUntil(s.areaId(), LocalDate.of(2026, 4, 18))).isEqualTo(daysBefore);

        // cadeia nova: 19 não recomenda, 20 recomenda, 21 a 23 bloqueiam, 24 recomenda
        assertThat(recommendedDates(s.areaId())).containsExactly(LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 24));
        for (int i = 4; i < SCENARIO_3_2.size(); i++) {
            LocalDate date = APR_15.plusDays(i);
            Map<String, Object> db = persisted(s.areaId(), date);
            Day expected = SCENARIO_3_2.get(i);
            assertThat(db.get("revision")).isEqualTo(2);
            assertThat(db.get("cycle_day")).isEqualTo(expected.cycleDay());
            assertThat(db.get("days_since_reference")).isEqualTo(expected.daysSinceReference());
            assertThat((BigDecimal) db.get(DH_COLUMN)).isEqualByComparingTo(expected.deficit());
            assertThat(db.get("irrigation_recommended")).isEqualTo(expected.recommended());
        }
        // revisões antigas preservadas: 19 e 23/04 recomendavam e deixaram de ser correntes
        assertThat(revisionRow(s.areaId(), LocalDate.of(2026, 4, 19), 1))
                .containsEntry("is_current", false).containsEntry("irrigation_recommended", true);
        assertThat(revisionRow(s.areaId(), LocalDate.of(2026, 4, 23), 1))
                .containsEntry("is_current", false).containsEntry("irrigation_recommended", true);

        // equivalência: calcular do zero, em sequência, com o IM já corrigido dá a mesma cadeia
        Setup fresh = setUp("Cenário 3.4 do zero", 4);
        for (int i = 0; i < 10; i++) {
            registerDay(fresh.areaId(), APR_15.plusDays(i), i == 4 ? "40" : "0");
            calculate(fresh.areaId(), APR_15.plusDays(i));
        }
        List<String> columns = List.of("cycle_day", "min_irrigation_interval_days", "days_since_reference",
                "afd_initial_mm", "afd_final_mm", DH_COLUMN, "irrigation_recommended", "no_recommendation_reason",
                "operating_time_hours", "applied_irrigation_mm");
        List<Map<String, Object>> reprocessed = currentRows(s.areaId());
        List<Map<String, Object>> sequential = currentRows(fresh.areaId());
        assertThat(reprocessed).hasSameSizeAs(sequential).hasSize(10);
        for (int i = 0; i < 10; i++) {
            for (String column : columns) {
                Object a = reprocessed.get(i).get(column);
                Object b = sequential.get(i).get(column);
                if (a instanceof BigDecimal ba) {
                    assertThat(ba).as("%s do dia %d", column, i + 1).isEqualByComparingTo((BigDecimal) b);
                } else {
                    assertThat(a).as("%s do dia %d", column, i + 1).isEqualTo(b);
                }
            }
        }
    }

    @Test
    void editingTheTrKeepsStoredBalancesAndReprocessUsesTheNewTr() throws Exception {
        Setup s = setUp("TR editado", 4);
        for (int i = 0; i < 9; i++) { // 15 a 23/04, cenário 3.1
            registerDay(s.areaId(), APR_15.plusDays(i), "0");
            calculate(s.areaId(), APR_15.plusDays(i));
        }
        List<Map<String, Object>> before = allRows(s.areaId());

        // editar o TR com balanços gravados é permitido e não toca nas linhas gravadas [PA-09]
        mvc.perform(put("/api/v1/areas/" + s.areaId() + "/management-plans/" + s.planId())
                        .contentType(MediaType.APPLICATION_JSON).content(planBody(s.cropId(), s.soilId(),
                                APR_15, null, 5)))
                .andExpect(status().isOk());
        assertThat(allRows(s.areaId())).isEqualTo(before);

        // reprocessar a partir de 19/04 usa TR = 5: 19/04 (4 dias) bloqueia, 20/04 (5 dias) recomenda
        reprocess(s.areaId(), LocalDate.of(2026, 4, 19)).andExpect(status().isOk());

        Day[] expected = {
                new Day(5, 4, "-12", "-20", "40", BLOCKED, null),
                new Day(6, 5, "-20", "-28", "48", null, "9.6000000000"),
                new Day(7, 1, "-28", "-36", "56", BLOCKED, null),
                new Day(8, 2, "-36", "-44", "64", BLOCKED, null),
                new Day(9, 3, "-44", "-52", "72", BLOCKED, null)};
        for (int i = 0; i < expected.length; i++) {
            LocalDate date = LocalDate.of(2026, 4, 19).plusDays(i);
            Map<String, Object> db = persisted(s.areaId(), date);
            assertThat(db.get("revision")).isEqualTo(2);
            assertThat(db.get("min_irrigation_interval_days")).isEqualTo(5);
            assertThat(db.get("cycle_day")).isEqualTo(expected[i].cycleDay());
            assertThat(db.get("days_since_reference")).isEqualTo(expected[i].daysSinceReference());
            assertThat(db.get("irrigation_recommended")).isEqualTo(expected[i].recommended());
            assertThat((BigDecimal) db.get(DH_COLUMN)).isEqualByComparingTo(expected[i].deficit());
            assertThat((BigDecimal) db.get("operating_time_hours"))
                    .isEqualByComparingTo(expected[i].recommended() ? expected[i].hours() : "0");
            // a revisão antiga guarda o TR com que foi calculada
            assertThat(revisionRow(s.areaId(), date, 1).get("min_irrigation_interval_days")).isEqualTo(4);
        }
        assertThat(recommendedDates(s.areaId())).containsExactly(LocalDate.of(2026, 4, 20));
    }

    // ---------------------------------------------------------------- legado (formato V6)

    @Test
    void legacyBalanceIsReadAsV6AndServesAsReferenceForNewCalculationAndReprocess() throws Exception {
        // área modelo: gera 15 a 18/04 pela API, que viram o histórico legado da área de teste
        Setup template = setUp("Modelo legado", 4);
        for (int i = 0; i < 4; i++) {
            registerDay(template.areaId(), APR_15.plusDays(i), "0");
            calculate(template.areaId(), APR_15.plusDays(i));
        }
        Setup s = setUp("Legado", 4);
        insertLegacyRows(template.areaId(), s, LocalDate.of(2026, 4, 17));

        // leitura pela API: sem cycleDay, TR e dias desde a referência; versão "1.0"
        MvcResult legacy = mvc.perform(get("/api/v1/areas/" + s.areaId() + "/water-balance/2026-04-17"))
                .andExpect(status().isOk()).andReturn();
        String legacyJson = legacy.getResponse().getContentAsString();
        assertThat((Object) JsonPath.read(legacyJson, "$.cycleDay")).isNull();
        assertThat((Object) JsonPath.read(legacyJson, "$.inputs.minIrrigationIntervalDays")).isNull();
        assertThat((Object) JsonPath.read(legacyJson, "$.inputs.daysSinceReference")).isNull();
        assertThat((String) JsonPath.read(legacyJson, "$.control.methodologyVersion")).isEqualTo("1.0");
        assertThat((Boolean) JsonPath.read(legacyJson, "$.results.irrigationRecommended")).isTrue();

        // o recomendado legado de 17/04 é a referência dos novos cálculos: 19/04 tem 2 dias, 20/04 tem 3 e
        // 21/04 tem 4 (recomenda). Se a referência fosse 15/04, 19/04 já recomendaria.
        for (int day = 19; day <= 21; day++) {
            registerDay(s.areaId(), LocalDate.of(2026, 4, day), "0");
        }
        calculateAndCheck(s, LocalDate.of(2026, 4, 19), 4, new Day(5, 2, "-12", "-20", "40", BLOCKED, null));
        calculateAndCheck(s, LocalDate.of(2026, 4, 20), 4, new Day(6, 3, "-20", "-28", "48", BLOCKED, null));
        calculateAndCheck(s, LocalDate.of(2026, 4, 21), 4, new Day(7, 4, "-28", "-36", "56", null, "11.2000000000"));

        // reprocessamento a partir de 19/04 com TR = 5: a referência vem do balanço legado de 17/04
        mvc.perform(put("/api/v1/areas/" + s.areaId() + "/management-plans/" + s.planId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(planBody(s.cropId(), s.soilId(), APR_15, null, 5)))
                .andExpect(status().isOk());
        MvcResult result = reprocess(s.areaId(), LocalDate.of(2026, 4, 19)).andExpect(status().isOk()).andReturn();
        String json = result.getResponse().getContentAsString();
        assertThat((Integer) JsonPath.read(json, "$.length()")).isEqualTo(3);
        assertThat((Integer) JsonPath.read(json, "$[0].inputs.daysSinceReference")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(json, "$[2].inputs.daysSinceReference")).isEqualTo(4);
        assertThat((Boolean) JsonPath.read(json, "$[2].results.irrigationRecommended")).isFalse(); // 4 < TR = 5
        for (int i = 0; i < 3; i++) {
            assertThat((String) JsonPath.read(json, "$[" + i + "].control.methodologyVersion")).isEqualTo("2.0");
            assertThat((Integer) JsonPath.read(json, "$[" + i + "].inputs.minIrrigationIntervalDays")).isEqualTo(5);
        }

        // as linhas legadas seguem intactas: revisão 1, corrente, versão "1.0", sem colunas novas
        for (int day = 15; day <= 18; day++) {
            Map<String, Object> row = persisted(s.areaId(), LocalDate.of(2026, 4, day));
            assertThat(row.get("revision")).isEqualTo(1);
            assertThat(row.get("methodology_version")).isEqualTo("1.0");
            assertThat(row.get("cycle_day")).isNull();
            assertThat(row.get("cycle_day_tr")).isEqualTo(day - 14);
        }
    }

    // ---------------------------------------------------------------- TR = 1 e TR = 10

    @Test
    void tr1RecommendsEveryDayWithPositiveDeficitFromTheSecondDay() throws Exception {
        Setup s = setUp("TR 1", 1);
        Day[] expected = {
                new Day(1, 0, "20", "12", "8", FIRST_DAY, null),
                new Day(2, 1, "12", "4", "16", null, "3.2000000000"),
                new Day(3, 1, "4", "-4", "24", null, "4.8000000000"),
                new Day(4, 1, "-4", "-12", "32", null, "6.4000000000")};
        for (int i = 0; i < expected.length; i++) {
            registerDay(s.areaId(), APR_15.plusDays(i), "0");
        }

        for (int i = 0; i < expected.length; i++) {
            calculateAndCheck(s, APR_15.plusDays(i), 1, expected[i]);
        }
    }

    @Test
    void tr10BlocksNineDaysAndRecommendsOnTheTenth() throws Exception {
        Setup s = setUp("TR 10", 10);
        Day[] expected = new Day[11]; // 15 a 25/04
        expected[0] = new Day(1, 0, "20", "12", "8", FIRST_DAY, null);
        for (int i = 1; i <= 9; i++) {
            expected[i] = new Day(i + 1, i, String.valueOf(20 - 8 * i), String.valueOf(12 - 8 * i),
                    String.valueOf(8 * (i + 1)), BLOCKED, null);
        }
        expected[10] = new Day(11, 10, "-60", "-68", "88", null, "17.6000000000");
        for (int i = 0; i < expected.length; i++) {
            registerDay(s.areaId(), APR_15.plusDays(i), "0");
        }

        for (int i = 0; i < expected.length; i++) {
            calculateAndCheck(s, APR_15.plusDays(i), 10, expected[i]);
        }
        assertThat(recommendedDates(s.areaId())).containsExactly(LocalDate.of(2026, 4, 25));
    }

    // ---------------------------------------------------------------- ordem das verificações

    @Test
    void verificationOrderIs400Then404Then422AndPreconditionsComeBeforeTheHistoryGap() throws Exception {
        UUID unknownArea = UUID.randomUUID();
        // 400 vem antes do 404: corpo inválido numa área inexistente
        mvc.perform(post(base(unknownArea) + "/calculate").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        // corpo válido numa área inexistente: 404
        mvc.perform(post(base(unknownArea) + "/calculate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2026-04-15\"}"))
                .andExpect(status().isNotFound());

        Setup s = setUp("Ordem", 4);
        // 19/04 sem os dias anteriores e sem meteorologia: as pré-condições (422) vêm antes da lacuna (422)
        MvcResult preconditions = mvc.perform(post(base(s.areaId()) + "/calculate")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2026-04-19\"}"))
                .andExpect(status().isUnprocessableEntity()).andReturn();
        assertThat((List<String>) JsonPath.read(preconditions.getResponse().getContentAsString(),
                "$.preconditions[*].code")).contains("WEATHER_MISSING");

        // balanço corrente já existente (422) vem antes das pré-condições: sem meteorologia, o erro é o da duplicidade
        registerDay(s.areaId(), APR_15, "0");
        calculate(s.areaId(), APR_15);
        jdbc.update("DELETE FROM daily_weather WHERE area_id = ? AND weather_date = ?", s.areaId(),
                Date.valueOf(APR_15));
        MvcResult duplicate = mvc.perform(post(base(s.areaId()) + "/calculate")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2026-04-15\"}"))
                .andExpect(status().isUnprocessableEntity()).andReturn();
        assertThat(duplicate.getResponse().getContentAsString()).doesNotContain("WEATHER_MISSING");
        assertThat(balanceCount(s.areaId())).isEqualTo(1);
    }

    // ---------------------------------------------------------------- imutabilidade depois da V7

    @Test
    void updateAndDeleteOfStoredBalancesStayRefusedIncludingTheNewColumns() throws Exception {
        Setup s = setUp("Imutável V7", 4);
        registerDay(s.areaId(), APR_15, "0");
        registerDay(s.areaId(), APR_15.plusDays(1), "0");
        calculate(s.areaId(), APR_15);
        calculate(s.areaId(), APR_15.plusDays(1));
        List<Map<String, Object>> before = allRows(s.areaId());

        for (String set : List.of("cycle_day = 7", "min_irrigation_interval_days = 9", "days_since_reference = 0",
                "afd_final_mm = 1", DH_COLUMN + " = 1", "irrigation_recommended = true")) {
            assertThatThrownBy(() -> jdbc.update("UPDATE daily_water_balance SET " + set + " WHERE area_id = ?",
                    s.areaId())).as(set).hasMessageContaining("immutable_daily_water_balance");
        }
        assertThatThrownBy(() -> jdbc.update("DELETE FROM daily_water_balance WHERE area_id = ?", s.areaId()))
                .hasMessageContaining("immutable_daily_water_balance");

        assertThat(allRows(s.areaId())).isEqualTo(before);
    }

    // ---------------------------------------------------------------- auxiliares

    /** Calcula o dia (201) e confere resposta e linha gravada contra o dia esperado do anexo. */
    private void calculateAndCheck(Setup s, LocalDate date, int tr, Day e) throws Exception {
        String json = calculate(s.areaId(), date);

        assertThat((String) JsonPath.read(json, "$.date")).isEqualTo(date.toString());
        assertThat((Integer) JsonPath.read(json, "$.cycleDay")).as("cycleDay de %s", date).isEqualTo(e.cycleDay());
        assertThat((Integer) JsonPath.read(json, "$.inputs.minIrrigationIntervalDays")).isEqualTo(tr);
        assertThat((Integer) JsonPath.read(json, "$.inputs.daysSinceReference"))
                .as("dias desde a referência de %s", date).isEqualTo(e.daysSinceReference());
        assertThat(dec(json, "$.results.afdInitialMm")).as("AFDi de %s", date).isEqualByComparingTo(e.afdi());
        assertThat(dec(json, "$.results.afdFinalMm")).as("AFDf de %s", date).isEqualByComparingTo(e.afdf());
        assertThat(dec(json, DH_JSON_PATH)).as("DH de %s", date).isEqualByComparingTo(e.deficit());
        assertThat((Boolean) JsonPath.read(json, "$.results.irrigationRecommended"))
                .as("recomendação de %s", date).isEqualTo(e.recommended());
        assertThat((Object) JsonPath.read(json, "$.results.noRecommendationReason")).isEqualTo(e.reason());
        assertThat(dec(json, "$.results.operatingTime.hours")).isEqualByComparingTo(e.recommended() ? e.hours() : "0");
        assertThat((String) JsonPath.read(json, "$.control.methodologyVersion")).isEqualTo("2.0");

        Map<String, Object> db = persisted(s.areaId(), date);
        assertThat(db.get("cycle_day")).isEqualTo(e.cycleDay());
        assertThat(db.get("min_irrigation_interval_days")).isEqualTo(tr);
        assertThat(db.get("days_since_reference")).isEqualTo(e.daysSinceReference());
        assertThat(db.get("cycle_day_tr")).isNull();
        assertThat(db.get("methodology_version")).isEqualTo("2.0");
        assertThat((BigDecimal) db.get(DH_COLUMN)).isEqualByComparingTo(e.deficit());
        assertThat(db.get("irrigation_recommended")).isEqualTo(e.recommended());
        assertThat(db.get("no_recommendation_reason")).isEqualTo(e.reason());
        BigDecimal hours = (BigDecimal) db.get("operating_time_hours");
        if (e.recommended()) {
            assertThat(hours.toPlainString()).isEqualTo(e.hours());
        } else {
            assertThat(hours).isEqualByComparingTo("0");
        }
    }

    private static String base(UUID areaId) {
        return "/api/v1/areas/" + areaId + "/water-balance";
    }

    private String calculate(UUID areaId, LocalDate date) throws Exception {
        return mvc.perform(post(base(areaId) + "/calculate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + date + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    }

    private org.springframework.test.web.servlet.ResultActions reprocess(UUID areaId, LocalDate date)
            throws Exception {
        return mvc.perform(post(base(areaId) + "/reprocess").contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\":\"" + date + "\"}"));
    }

    private static BigDecimal dec(String json, String path) {
        return new BigDecimal(JsonPath.read(json, path).toString());
    }

    private Map<String, Object> persisted(UUID areaId, LocalDate date) {
        return jdbc.queryForMap("SELECT * FROM daily_water_balance WHERE area_id = ? AND balance_date = ? "
                + "AND is_current", areaId, Date.valueOf(date));
    }

    private Map<String, Object> revisionRow(UUID areaId, LocalDate date, int revision) {
        return jdbc.queryForMap("SELECT * FROM daily_water_balance WHERE area_id = ? AND balance_date = ? "
                + "AND revision = ?", areaId, Date.valueOf(date), revision);
    }

    private List<Map<String, Object>> rowsUntil(UUID areaId, LocalDate last) {
        return jdbc.queryForList("SELECT * FROM daily_water_balance WHERE area_id = ? AND balance_date <= ? "
                + "ORDER BY balance_date, revision", areaId, Date.valueOf(last));
    }

    private List<Map<String, Object>> currentRows(UUID areaId) {
        return jdbc.queryForList("SELECT * FROM daily_water_balance WHERE area_id = ? AND is_current "
                + "ORDER BY balance_date", areaId);
    }

    private List<Map<String, Object>> allRows(UUID areaId) {
        return jdbc.queryForList("SELECT * FROM daily_water_balance WHERE area_id = ? "
                + "ORDER BY balance_date, revision", areaId);
    }

    private int balanceCount(UUID areaId) {
        return jdbc.queryForObject("SELECT count(*) FROM daily_water_balance WHERE area_id = ?",
                Integer.class, areaId);
    }

    private List<LocalDate> recommendedDates(UUID areaId) {
        return jdbc.queryForList("SELECT balance_date FROM daily_water_balance WHERE area_id = ? AND is_current "
                + "AND irrigation_recommended ORDER BY balance_date", Date.class, areaId).stream()
                .map(Date::toLocalDate).toList();
    }

    /**
     * Copia as linhas correntes da área modelo (15 a 18/04) para a área de teste no formato V6: sem
     * {@code cycle_day}, TR e dias desde a referência, com {@code cycle_day_tr}, versão "1.0" e a recomendação
     * da regra antiga só em {@code recommendedDate}.
     */
    private void insertLegacyRows(UUID templateAreaId, Setup target, LocalDate recommendedDate) {
        List<String> columns = jdbc.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_name = 'daily_water_balance' ORDER BY ordinal_position", String.class);
        String select = columns.stream().map(c -> switch (c) {
            case "id" -> "gen_random_uuid()";
            case "area_id" -> "'" + target.areaId() + "'::uuid";
            case "crop_id" -> "'" + target.cropId() + "'::uuid";
            case "soil_profile_id" -> "'" + target.soilId() + "'::uuid";
            case "management_plan_id" -> "'" + target.planId() + "'::uuid";
            case "cycle_day", "min_irrigation_interval_days", "days_since_reference" -> "NULL";
            case "cycle_day_tr" -> "cycle_day";
            case "methodology_version" -> "'1.0'";
            case "irrigation_recommended" -> "(balance_date = DATE '" + recommendedDate + "')";
            case "no_recommendation_reason" ->
                    "CASE WHEN balance_date = DATE '" + recommendedDate + "' THEN NULL ELSE no_recommendation_reason END";
            default -> c;
        }).collect(java.util.stream.Collectors.joining(", "));
        int inserted = jdbc.update("INSERT INTO daily_water_balance (" + String.join(", ", columns) + ") SELECT "
                + select + " FROM daily_water_balance WHERE area_id = ? AND is_current", templateAreaId);
        assertThat(inserted).isEqualTo(4);
    }

    private Setup setUp(String name, int tr) throws Exception {
        return setUp(name, tr, null);
    }

    /** Solo, cultura, área e plano iniciando em 15/04/2026, com os dados comuns do anexo. */
    private Setup setUp(String name, int tr, LocalDate endDate) throws Exception {
        UUID soilId = create("/api/v1/soil-profiles", "{\"soilType\":\"Solo " + name + "\","
                + "\"fieldCapacityGravimetricPct\":30,\"permanentWiltingPointGravimetricPct\":20,"
                + "\"bulkDensity\":1.0}");
        UUID cropId = create("/api/v1/crops", "{\"name\":\"Cultura " + name + "\",\"kc\":1.0,\"rootDepthMm\":400}");
        UUID areaId = create("/api/v1/areas", "{\"name\":\"" + name + "\"}");
        UUID planId = createPlan(areaId, cropId, soilId, APR_15, endDate, tr);
        return new Setup(areaId, cropId, soilId, planId);
    }

    private UUID createPlan(UUID areaId, UUID cropId, UUID soilId, LocalDate start, LocalDate end, int tr)
            throws Exception {
        return create("/api/v1/areas/" + areaId + "/management-plans", planBody(cropId, soilId, start, end, tr));
    }

    private static String planBody(UUID cropId, UUID soilId, LocalDate start, LocalDate end, int tr) {
        return "{\"cropId\":\"" + cropId + "\",\"soilProfileId\":\"" + soilId + "\",\"startDate\":\"" + start + "\","
                + (end == null ? "" : "\"endDate\":\"" + end + "\",")
                + "\"fFactor\":0.50,\"sprinklerRateMmPerHour\":5,\"minIrrigationIntervalDays\":" + tr + "}";
    }

    /** ETP = 8 mm e P = 0 (dados comuns do anexo) e o IM do dia. */
    private void registerDay(UUID areaId, LocalDate date, String manualIrrigationMm) throws Exception {
        mvc.perform(post("/api/v1/areas/" + areaId + "/daily-weather").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + date + "\",\"etpMm\":8,\"precipitationMm\":0}"))
                .andExpect(status().isOk());
        registerManualIrrigation(areaId, date, manualIrrigationMm);
    }

    private void registerManualIrrigation(UUID areaId, LocalDate date, String mm) throws Exception {
        mvc.perform(post("/api/v1/areas/" + areaId + IM_ROUTE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + date + "\",\"" + IM_FIELD + "\":" + mm + "}"))
                .andExpect(status().isOk());
    }

    private UUID create(String path, String body) throws Exception {
        MvcResult result = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
    }
}
