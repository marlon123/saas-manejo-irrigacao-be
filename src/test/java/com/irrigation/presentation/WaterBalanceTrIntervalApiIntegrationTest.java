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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regra de recomendação por TR e DH e Lâmina Aplicada (LA) ponta a ponta: API real sobre o PostgreSQL real
 * (spec afd-final-irrigation-recommendation-correction, metodologia 3.0). Cobre a recomendação por TR (1, 4 e
 * 10) sem bloqueio no primeiro dia, a cadeia Op3 = Op1 + LA do dia anterior, a troca de plano, a edição do TR
 * com reprocessamento (LA gravado imutável), a leitura de linha anterior à V9 (LA nulo lido como 0), a ordem
 * das verificações e a imutabilidade das linhas gravadas.
 *
 * <p>Dados comuns: CC = 30 %, PMP = 20 %, D = 1,00, Z = 400 mm (CAD = 40 mm), F = 0,50 (CAD × F = 20 mm),
 * KC = 1,0, ETP = 8 mm (ETc = 8 mm), P = 0, IM = 0, taxa de 5 mm/h e plano começando em 15/04/2026. Com IM = 0
 * e sem irrigação, a AFDf cai 8 mm por dia (12, 4, −4, −12) e o DH é 8, 16, 24, 32. Os valores esperados são
 * literais calculados à mão, não uma fórmula reescrita no teste.
 */
class WaterBalanceTrIntervalApiIntegrationTest extends PostgresIntegrationTest {

    private static final String IM_ROUTE = "/manual-irrigation";
    private static final String IM_FIELD = "manualIrrigationMm";
    private static final String DH_JSON_PATH = "$.results.waterDeficitMm";
    private static final String DH_COLUMN = "water_deficit_mm";

    private static final LocalDate APR_15 = LocalDate.of(2026, 4, 15);

    @Autowired
    MockMvc mvc;

    /** Valores esperados de um dia. {@code hours} nulo significa sem recomendação. */
    private record Day(int cycleDay, String afdi, String afdf, String deficit, String la, String hours) {
        boolean recommended() {
            return hours != null;
        }
    }

    private record Setup(UUID areaId, UUID cropId, UUID soilId, UUID planId) {
    }

    // TR = 4 (limiar DH >= 12), IM = 0. Dia 2: DH 16 recomenda e LA = 16; no dia 3 o Op3 = −4 + 16 = 12.
    private static final List<Day> TR4_CHAIN = List.of(
            new Day(1, "20", "12", "8", "0", null),
            new Day(2, "12", "4", "16", "16", "3.2000000000"),
            new Day(3, "4", "12", "8", "0", null),
            new Day(4, "12", "4", "16", "16", "3.2000000000"),
            new Day(5, "4", "12", "8", "0", null));

    // ---------------------------------------------------------------- TR = 4, cadeia com LA

    @Test
    void tr4RecommendsWhenDhReachesTwelveAndLaFeedsTheNextDay() throws Exception {
        Setup s = setUp("TR 4 com LA", 4);
        for (int i = 0; i < TR4_CHAIN.size(); i++) {
            registerDay(s.areaId(), APR_15.plusDays(i), "0");
        }

        for (int i = 0; i < TR4_CHAIN.size(); i++) {
            calculateAndCheck(s, APR_15.plusDays(i), 4, TR4_CHAIN.get(i));
        }

        // recomenda nos dias 2 e 4; o dia 1 (DH 8 < 12) não recomenda, sem motivo
        assertThat(recommendedDates(s.areaId())).containsExactly(
                LocalDate.of(2026, 4, 16), LocalDate.of(2026, 4, 18));
    }

    // ---------------------------------------------------------------- TR = 1 e TR = 10

    @Test
    void tr1RecommendsEveryDayIncludingTheFirstDay() throws Exception {
        Setup s = setUp("TR 1", 1);
        for (int i = 0; i < 4; i++) {
            registerDay(s.areaId(), APR_15.plusDays(i), "0");
        }

        // dia 1: DH 8 >= 2 recomenda (sem bloqueio de primeiro dia); LA = 8 sustenta Op3 = 4 + 8 = 12
        calculateAndCheck(s, APR_15, 1, new Day(1, "20", "12", "8", "8", "1.6000000000"));
        calculateAndCheck(s, APR_15.plusDays(1), 1, new Day(2, "12", "12", "8", "8", "1.6000000000"));
        calculateAndCheck(s, APR_15.plusDays(2), 1, new Day(3, "12", "12", "8", "8", "1.6000000000"));
        calculateAndCheck(s, APR_15.plusDays(3), 1, new Day(4, "12", "12", "8", "8", "1.6000000000"));

        assertThat(recommendedDates(s.areaId())).hasSize(4);
    }

    @Test
    void tr10NeedsDhOfThirtyAndRecommendsOnTheFourthDay() throws Exception {
        Setup s = setUp("TR 10", 10);
        for (int i = 0; i < 5; i++) {
            registerDay(s.areaId(), APR_15.plusDays(i), "0");
        }

        // DH 8, 16, 24 abaixo de 3 x 10 = 30; dia 4 chega a 32 e recomenda (LA = 32); dia 5: Op3 = −20 + 32
        calculateAndCheck(s, APR_15, 10, new Day(1, "20", "12", "8", "0", null));
        calculateAndCheck(s, APR_15.plusDays(1), 10, new Day(2, "12", "4", "16", "0", null));
        calculateAndCheck(s, APR_15.plusDays(2), 10, new Day(3, "4", "-4", "24", "0", null));
        calculateAndCheck(s, APR_15.plusDays(3), 10, new Day(4, "-4", "-12", "32", "32", "6.4000000000"));
        calculateAndCheck(s, APR_15.plusDays(4), 10, new Day(5, "-12", "12", "8", "0", null));

        assertThat(recommendedDates(s.areaId())).containsExactly(LocalDate.of(2026, 4, 18));
    }

    // ---------------------------------------------------------------- troca de plano

    @Test
    void planSwitchStartsANewChainFromCadTimesFAndRestartsTheTurnWithZeroPreviousLa() throws Exception {
        LocalDate apr18 = LocalDate.of(2026, 4, 18);
        LocalDate apr19 = LocalDate.of(2026, 4, 19);
        Setup a = setUp("Troca de plano", 4, apr18);
        for (int i = 0; i < 6; i++) {
            registerDay(a.areaId(), APR_15.plusDays(i), "0");
        }
        for (int i = 0; i < 4; i++) { // plano A: 15 a 18/04, TR = 4
            calculateAndCheck(a, APR_15.plusDays(i), 4, TR4_CHAIN.get(i));
        }
        // o usuário desativa o plano A e cria o plano B, ativo, a partir de 19/04
        mvc.perform(put("/api/v1/areas/" + a.areaId() + "/management-plans/" + a.planId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(planBody(a.cropId(), a.soilId(), APR_15, apr18, 4, false)))
                .andExpect(status().isOk());
        createPlan(a.areaId(), a.cropId(), a.soilId(), apr19, null, 2);
        // 19/04, cycleDay = 1 do plano B (TR = 2, limiar 5): cadeia nova, AFDi = CAD x F = 20 (não a AFDf de
        // 18/04); LA anterior = 0, Op1 = 20 − 8 = 12 <= AFDi, AFDf = 12; DH = 20 − 12 = 8 >= 5 recomenda, LA = 8
        calculateAndCheck(a, apr19, 2, new Day(1, "20", "12", "8", "8", "1.6000000000"));
        // 20/04, cycleDay = 2: Op1 = 12 − 8 = 4, Op3 = 4 + 8 = 12 <= Op2 = 20, AFDf = 12; DH = 20 − 12 = 8
        // recomenda, LA = 8
        calculateAndCheck(a, LocalDate.of(2026, 4, 20), 2, new Day(2, "12", "12", "8", "8", "1.6000000000"));
    }

    // ---------------------------------------------------------------- edição do TR e reprocessamento

    @Test
    void editingTheTrKeepsStoredBalancesAndReprocessKeepsTheRecordedLa() throws Exception {
        Setup s = setUp("TR editado", 4);
        for (int i = 0; i < 5; i++) { // 15 a 19/04, cadeia TR = 4
            registerDay(s.areaId(), APR_15.plusDays(i), "0");
            calculate(s.areaId(), APR_15.plusDays(i));
        }
        List<Map<String, Object>> before = allRows(s.areaId());

        // editar o TR com balanços gravados é permitido e não toca nas linhas gravadas
        mvc.perform(put("/api/v1/areas/" + s.areaId() + "/management-plans/" + s.planId())
                        .contentType(MediaType.APPLICATION_JSON).content(planBody(s.cropId(), s.soilId(),
                                APR_15, null, 1)))
                .andExpect(status().isOk());
        assertThat(allRows(s.areaId())).isEqualTo(before);

        // reprocessar a partir de 17/04 com TR = 1 (limiar DH >= 2): os três dias passam a recomendar,
        // mas o LA gravado é o fato da irrigação: 0 no dia 17, 16 no dia 18, 0 no dia 19
        reprocess(s.areaId(), LocalDate.of(2026, 4, 17)).andExpect(status().isOk());

        Day[] expected = {
                new Day(3, "4", "12", "8", "0", "1.6000000000"),
                new Day(4, "12", "4", "16", "16", "3.2000000000"),
                new Day(5, "4", "12", "8", "0", "1.6000000000")};
        for (int i = 0; i < expected.length; i++) {
            LocalDate date = LocalDate.of(2026, 4, 17).plusDays(i);
            Map<String, Object> db = persisted(s.areaId(), date);
            assertThat(db.get("revision")).isEqualTo(2);
            assertThat(db.get("min_irrigation_interval_days")).isEqualTo(1);
            assertThat(db.get("cycle_day")).isEqualTo(expected[i].cycleDay());
            assertThat(db.get("irrigation_recommended")).isEqualTo(true);
            assertThat((BigDecimal) db.get("afd_initial_mm")).isEqualByComparingTo(expected[i].afdi());
            assertThat((BigDecimal) db.get("afd_final_mm")).isEqualByComparingTo(expected[i].afdf());
            assertThat((BigDecimal) db.get(DH_COLUMN)).isEqualByComparingTo(expected[i].deficit());
            assertThat((BigDecimal) db.get("applied_depth")).isEqualByComparingTo(expected[i].la());
            assertThat((BigDecimal) db.get("operating_time_hours")).isEqualByComparingTo(expected[i].hours());
            // a revisão antiga guarda o TR e o LA com que foi calculada
            Map<String, Object> old = revisionRow(s.areaId(), date, 1);
            assertThat(old.get("min_irrigation_interval_days")).isEqualTo(4);
            assertThat((BigDecimal) old.get("applied_depth")).isEqualByComparingTo(expected[i].la());
        }
        // os dias 15 e 16 não foram tocados
        assertThat(persisted(s.areaId(), APR_15).get("revision")).isEqualTo(1);
        assertThat(persisted(s.areaId(), APR_15.plusDays(1)).get("revision")).isEqualTo(1);
    }

    // ---------------------------------------------------------------- linha anterior à V9

    @Test
    void preV9BalanceHasNullLaReadAsZeroAndServesAsPreviousDay() throws Exception {
        Setup template = setUp("Modelo pré-V9", 4);
        for (int i = 0; i < 3; i++) {
            registerDay(template.areaId(), APR_15.plusDays(i), "0");
            calculate(template.areaId(), APR_15.plusDays(i));
        }
        Setup target = setUp("Alvo pré-V9", 4);
        insertPreV9Rows(template.areaId(), target);
        registerDay(target.areaId(), APR_15.plusDays(3), "0");

        // leitura do dia legado: LA nulo sai como 0, sem erro
        MvcResult legacy = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get(base(target.areaId()) + "/2026-04-17"))
                .andExpect(status().isOk()).andReturn();
        assertThat(dec(legacy.getResponse().getContentAsString(), "$.results.appliedDepthMm"))
                .isEqualByComparingTo("0");
        assertThat((String) JsonPath.read(legacy.getResponse().getContentAsString(),
                "$.control.methodologyVersion")).isEqualTo("2.0");

        // o dia seguinte é calculado usando a AFDf do dia legado (12) e LA anterior 0:
        // Op1 = 12 − 8 = 4; Op3 = 4 + 0; AFDf = 4; DH = 16 recomenda; LA = 16
        calculateAndCheck(target, APR_15.plusDays(3), 4, new Day(4, "12", "4", "16", "16", "3.2000000000"));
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

    // ---------------------------------------------------------------- imutabilidade

    @Test
    void updateAndDeleteOfStoredBalancesStayRefusedIncludingTheNewColumns() throws Exception {
        Setup s = setUp("Imutável V9", 4);
        registerDay(s.areaId(), APR_15, "0");
        registerDay(s.areaId(), APR_15.plusDays(1), "0");
        calculate(s.areaId(), APR_15);
        calculate(s.areaId(), APR_15.plusDays(1));
        List<Map<String, Object>> before = allRows(s.areaId());

        for (String set : List.of("cycle_day = 7", "min_irrigation_interval_days = 9", "days_since_reference = 0",
                "applied_depth = 1", "first_day_of_first_plan = false",
                "afd_final_mm = 1", DH_COLUMN + " = 1", "irrigation_recommended = true")) {
            assertThatThrownBy(() -> jdbc.update("UPDATE daily_water_balance SET " + set + " WHERE area_id = ?",
                    s.areaId())).as(set).hasMessageContaining("immutable_daily_water_balance");
        }
        assertThatThrownBy(() -> jdbc.update("DELETE FROM daily_water_balance WHERE area_id = ?", s.areaId()))
                .hasMessageContaining("immutable_daily_water_balance");

        assertThat(allRows(s.areaId())).isEqualTo(before);
    }

    // ---------------------------------------------------------------- auxiliares

    /** Calcula o dia (201) e confere resposta e linha gravada contra o dia esperado. */
    private void calculateAndCheck(Setup s, LocalDate date, int tr, Day e) throws Exception {
        String json = calculate(s.areaId(), date);

        assertThat((String) JsonPath.read(json, "$.date")).isEqualTo(date.toString());
        assertThat((Integer) JsonPath.read(json, "$.cycleDay")).as("cycleDay de %s", date).isEqualTo(e.cycleDay());
        assertThat((Integer) JsonPath.read(json, "$.inputs.minIrrigationIntervalDays")).isEqualTo(tr);
        assertThat((Object) JsonPath.read(json, "$.inputs.daysSinceReference")).isNull();
        assertThat(dec(json, "$.results.afdInitialMm")).as("AFDi de %s", date).isEqualByComparingTo(e.afdi());
        assertThat(dec(json, "$.results.afdFinalMm")).as("AFDf de %s", date).isEqualByComparingTo(e.afdf());
        assertThat(dec(json, DH_JSON_PATH)).as("DH de %s", date).isEqualByComparingTo(e.deficit());
        assertThat(dec(json, "$.results.appliedDepthMm")).as("LA de %s", date).isEqualByComparingTo(e.la());
        assertThat((Boolean) JsonPath.read(json, "$.results.irrigationRecommended"))
                .as("recomendação de %s", date).isEqualTo(e.recommended());
        assertThat((Object) JsonPath.read(json, "$.results.noRecommendationReason")).isNull();
        assertThat(dec(json, "$.results.operatingTime.hours"))
                .isEqualByComparingTo(e.recommended() ? new BigDecimal(e.hours()).setScale(4,
                        java.math.RoundingMode.HALF_UP).toPlainString() : "0");
        assertThat((String) JsonPath.read(json, "$.control.methodologyVersion")).isEqualTo("5.0");

        Map<String, Object> db = persisted(s.areaId(), date);
        assertThat(db.get("cycle_day")).isEqualTo(e.cycleDay());
        assertThat(db.get("min_irrigation_interval_days")).isEqualTo(tr);
        assertThat(db.get("days_since_reference")).isNull();
        assertThat(db.get("cycle_day_tr")).isNull();
        assertThat(db.get("methodology_version")).isEqualTo("5.0");
        assertThat((BigDecimal) db.get(DH_COLUMN)).isEqualByComparingTo(e.deficit());
        assertThat((BigDecimal) db.get("applied_depth")).isEqualByComparingTo(e.la());
        assertThat(db.get("irrigation_recommended")).isEqualTo(e.recommended());
        assertThat(db.get("no_recommendation_reason")).isNull();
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
     * Copia as linhas correntes da área modelo (15 a 17/04) para a área de teste no formato anterior à V9:
     * sem {@code applied_depth} e sem {@code first_day_of_first_plan} (nulos) e com versão "2.0".
     */
    private void insertPreV9Rows(UUID templateAreaId, Setup target) {
        List<String> columns = jdbc.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_name = 'daily_water_balance' ORDER BY ordinal_position", String.class);
        String select = columns.stream().map(c -> switch (c) {
            case "id" -> "gen_random_uuid()";
            case "area_id" -> "'" + target.areaId() + "'::uuid";
            case "crop_id" -> "'" + target.cropId() + "'::uuid";
            case "soil_profile_id" -> "'" + target.soilId() + "'::uuid";
            case "management_plan_id" -> "'" + target.planId() + "'::uuid";
            case "applied_depth", "first_day_of_first_plan" -> "NULL";
            case "methodology_version" -> "'2.0'";
            default -> c;
        }).collect(java.util.stream.Collectors.joining(", "));
        int inserted = jdbc.update("INSERT INTO daily_water_balance (" + String.join(", ", columns) + ") SELECT "
                + select + " FROM daily_water_balance WHERE area_id = ? AND is_current", templateAreaId);
        assertThat(inserted).isEqualTo(3);
    }

    private Setup setUp(String name, int tr) throws Exception {
        return setUp(name, tr, null);
    }

    /** Solo, cultura, área e plano iniciando em 15/04/2026, com os dados comuns. */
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
        return planBody(cropId, soilId, start, end, tr, true);
    }

    private static String planBody(UUID cropId, UUID soilId, LocalDate start, LocalDate end, int tr,
                                   boolean active) {
        return "{\"cropId\":\"" + cropId + "\",\"soilProfileId\":\"" + soilId + "\",\"startDate\":\"" + start + "\","
                + "\"endDate\":\"" + (end == null ? "2999-12-31" : end) + "\",\"active\":" + active + ","
                + "\"fFactor\":0.50,\"sprinklerRateMmPerHour\":5,\"minIrrigationIntervalDays\":" + tr + ",\"irrigationSystem\":\"SPRINKLER\"}";
    }

    /** ETP = 8 mm e P = 0 (dados comuns) e o IM do dia. */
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
