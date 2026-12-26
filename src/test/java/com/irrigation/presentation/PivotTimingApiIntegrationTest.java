package com.irrigation.presentation;

import com.irrigation.support.PostgresIntegrationTest;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tempo de irrigação do pivô central e sistema de irrigação do balanço, ponta a ponta (metodologia 4.0): API real
 * sobre o PostgreSQL real. Cada cenário calcula uma cadeia de dias (201) e confere o mesmo resultado no cálculo,
 * na consulta de um dia, na listagem e no reprocessamento, além das colunas gravadas.
 *
 * <p>Dados comuns: CC = 30 %, PMP = 20 %, D = 1,00, Z = 400 mm (CAD = 40 mm), F = 0,50 (CAD x F = 20 mm), Kc = 1,0,
 * ETP = 8 mm, P = 0, IM = 0, taxa do aspersor de 5 mm/h e plano começando em 15/04/2026. Sem irrigação a AFDf
 * cai 8 mm por dia e o DH é 8, 16, 24, 32. Com a recomendação, o LA do dia (= DH) sustenta a AFDf do dia
 * seguinte e o DH volta a 8. A recomendação sai com DH >= 2 (TR 1), DH >= 5 (TR 2) ou DH >= 3 x TR. Os valores
 * esperados são literais calculados à mão e as linhas da tabela do pivô são as do design: DH 8 cai na linha de
 * 25 %, 8,8 mm e 29,76 h; DH 16 cai na linha de 10 %, 22,0 mm e 74,40 h com {@code CONFIGURATION_FOUND}; DH acima
 * de 22,05 gera {@code REIRRIGATION_REQUIRED}.
 *
 * <p><strong>Validates: Requirements 3.2, 5.1, 5.2, 5.3, 7.1, 7.2, 7.3, 7.5, 8.1, 8.3, 8.4, 9.5, 9.17, 12.1, 12.9,
 * 12.10</strong>
 */
class PivotTimingApiIntegrationTest extends PostgresIntegrationTest {

    private static final LocalDate APR_15 = LocalDate.of(2026, 4, 15);
    private static final String PIVOT = "CENTER_PIVOT";
    private static final String SPRINKLER = "SPRINKLER";

    @Autowired
    MockMvc mvc;

    private record Setup(UUID areaId, UUID cropId, UUID soilId, UUID planId) {
    }

    /**
     * Resultado esperado de um dia. {@code hours} nulo significa dia não recomendado (tempo 0, sem pivotTiming).
     * {@code status} nulo com {@code hours} presente significa recomendado sem pivotTiming (aspersor).
     */
    private record Exp(String dh, String hours, String status, Integer speed, String depth, String lap) {

        static Exp notRecommended(String dh) {
            return new Exp(dh, null, null, null, null, null);
        }

        static Exp sprinkler(String dh, String hours) {
            return new Exp(dh, hours, null, null, null, null);
        }

        /** Configuração máxima encontrada (DH de 14,8 a 22,0): 10 %, 22,0 mm, 74,40 h. */
        static Exp maxFound(String dh) {
            return new Exp(dh, "74.4", "CONFIGURATION_FOUND", 10, "22.0", "74.40");
        }

        /** DH acima de 22,05: configuração máxima com nova irrigação necessária. */
        static Exp reirrigation(String dh) {
            return new Exp(dh, "74.4", "REIRRIGATION_REQUIRED", 10, "22.0", "74.40");
        }

        /** DH de 8: linha de 25 %, 8,8 mm, 29,76 h. */
        static Exp found25(String dh) {
            return new Exp(dh, "29.76", "CONFIGURATION_FOUND", 25, "8.8", "29.76");
        }

        boolean recommended() {
            return hours != null;
        }
    }

    // ---------------------------------------------------------------- pivô: configuração encontrada e dia não recomendado

    @Test
    void pivotPlanTr4HasNoTimingOnNonRecommendedDaysAndTheMaximumRowWhenDhIsSixteen() throws Exception {
        runScenario("Pivô TR4", PIVOT, 4, List.of(
                Exp.notRecommended("8"), Exp.maxFound("16"), Exp.notRecommended("8"),
                Exp.maxFound("16"), Exp.notRecommended("8")));
    }

    @Test
    void pivotPlanTr1FindsTheTwentyFivePercentRowEveryDay() throws Exception {
        runScenario("Pivô TR1", PIVOT, 1, List.of(Exp.found25("8"), Exp.found25("8"), Exp.found25("8")));
    }

    // ---------------------------------------------------------------- pivô: nova irrigação necessária (TR 8 a 10)

    @ParameterizedTest(name = "TR {0}: todo dia recomendado de plano de pivô é REIRRIGATION_REQUIRED")
    @ValueSource(ints = {8, 9, 10})
    void everyRecommendedDayOfAPivotPlanIsReirrigationRequiredWhenTrIsEightToTen(int tr) throws Exception {
        // limiar 3 x TR: TR 8 recomenda no dia 3 (DH 24); TR 9 (27) e TR 10 (30) recomendam no dia 4 (DH 32)
        List<Exp> days = tr == 8
                ? List.of(Exp.notRecommended("8"), Exp.notRecommended("16"), Exp.reirrigation("24"),
                        Exp.notRecommended("8"), Exp.notRecommended("16"))
                : List.of(Exp.notRecommended("8"), Exp.notRecommended("16"), Exp.notRecommended("24"),
                        Exp.reirrigation("32"), Exp.notRecommended("8"));
        runScenario("Pivô TR" + tr, PIVOT, tr, days);
    }

    // ---------------------------------------------------------------- aspersor

    @Test
    void sprinklerPlanTr4KeepsDhOverTheRateAndHasNoPivotTiming() throws Exception {
        runScenario("Aspersor TR4", SPRINKLER, 4, List.of(
                Exp.notRecommended("8"), Exp.sprinkler("16", "3.2"), Exp.notRecommended("8"),
                Exp.sprinkler("16", "3.2"), Exp.notRecommended("8")));
    }

    @Test
    void sprinklerPlanTr8KeepsDhOverTheRateEvenWhenDhExceedsTheMaximumPivotDepth() throws Exception {
        runScenario("Aspersor TR8", SPRINKLER, 8, List.of(
                Exp.notRecommended("8"), Exp.notRecommended("16"), Exp.sprinkler("24", "4.8"),
                Exp.notRecommended("8"), Exp.notRecommended("16")));
    }

    // ---------------------------------------------------------------- balanços legados

    @Test
    void legacyBalancesAreReadWithoutPivotTimingAndWithoutIrrigationSystemAndKeepTheStoredOperatingTime()
            throws Exception {
        Setup template = setUp("Modelo legado", 4, SPRINKLER);
        for (int i = 0; i < 3; i++) {
            registerDay(template.areaId(), APR_15.plusDays(i));
            calculate(template.areaId(), APR_15.plusDays(i));
        }

        for (String version : List.of("1.0", "2.0", "3.0")) {
            Setup target = setUp("Legado " + version, 4, SPRINKLER);
            insertLegacyRows(template.areaId(), target, version);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_water_balance WHERE area_id = ? "
                    + "AND methodology_version = ? AND irrigation_system IS NULL AND pivot_timing_status IS NULL",
                    Integer.class, target.areaId(), version)).isEqualTo(3);

            // dia 16/04 (DH 16 recomendado, 3,2 h gravadas) e dia 15/04 (não recomendado, 0 h)
            for (Object[] day : new Object[][] {{APR_15, false, "0"}, {APR_15.plusDays(1), true, "3.2"}}) {
                LocalDate date = (LocalDate) day[0];
                DocumentContext one = JsonPath.parse(getBody(base(target.areaId()) + "/" + date));
                assertLegacy(one, "$", date, version, (boolean) day[1], (String) day[2]);
            }
            DocumentContext list = JsonPath.parse(getBody(base(target.areaId())));
            assertThat((Integer) list.read("$.content.length()")).isEqualTo(3);
            for (int i = 0; i < 3; i++) {
                LocalDate date = LocalDate.parse(list.read("$.content[" + i + "].date"));
                int index = (int) java.time.temporal.ChronoUnit.DAYS.between(APR_15, date);
                assertLegacy(list, "$.content[" + i + "]", date, version, index == 1, index == 1 ? "3.2" : "0");
            }
        }
    }

    private void assertLegacy(DocumentContext json, String p, LocalDate date, String version, boolean recommended,
                              String hours) {
        assertThat((String) json.read(p + ".date")).isEqualTo(date.toString());
        assertThat((String) json.read(p + ".control.methodologyVersion")).isEqualTo(version);
        assertThat((Object) json.read(p + ".inputs.irrigationSystem")).as("irrigationSystem de %s", version).isNull();
        assertThat((Object) json.read(p + ".results.pivotTiming")).as("pivotTiming de %s", version).isNull();
        assertThat((Boolean) json.read(p + ".results.irrigationRecommended")).isEqualTo(recommended);
        assertThat(dec(json, p + ".results.operatingTime.hours")).as("operatingTime de %s", version)
                .isEqualByComparingTo(hours);
    }

    /**
     * Copia as linhas correntes do modelo (aspersor, versão 4.0) para a área alvo no formato de uma versão
     * anterior: sem sistema de irrigação e sem pivô; "2.0" sem LA e sem marca de primeiro dia; "1.0" também sem o
     * contexto do ciclo (cycle_day nulo exige cycle_day_tr, a coluna legada). {@code operating_time_hours} é copiado.
     */
    private void insertLegacyRows(UUID templateAreaId, Setup target, String version) {
        Map<String, String> overrides = new HashMap<>();
        overrides.put("id", "gen_random_uuid()");
        overrides.put("area_id", "'" + target.areaId() + "'::uuid");
        overrides.put("crop_id", "'" + target.cropId() + "'::uuid");
        overrides.put("soil_profile_id", "'" + target.soilId() + "'::uuid");
        overrides.put("management_plan_id", "'" + target.planId() + "'::uuid");
        overrides.put("methodology_version", "'" + version + "'");
        overrides.put("irrigation_system", "NULL");
        overrides.put("pivot_timing_status", "NULL");
        overrides.put("pivot_speed_percent", "NULL");
        overrides.put("pivot_depth_mm", "NULL");
        overrides.put("pivot_lap_time_hours", "NULL");
        if (!version.equals("3.0")) {
            overrides.put("applied_depth", "NULL");
            overrides.put("first_day_of_first_plan", "NULL");
        }
        if (version.equals("1.0")) {
            overrides.put("cycle_day_tr", "cycle_day");
            overrides.put("cycle_day", "NULL");
            overrides.put("min_irrigation_interval_days", "NULL");
            overrides.put("days_since_reference", "NULL");
        }
        List<String> columns = jdbc.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_name = 'daily_water_balance' ORDER BY ordinal_position", String.class);
        String select = columns.stream().map(c -> overrides.getOrDefault(c, c)).collect(Collectors.joining(", "));
        int inserted = jdbc.update("INSERT INTO daily_water_balance (" + String.join(", ", columns) + ") SELECT "
                + select + " FROM daily_water_balance WHERE area_id = ? AND is_current", templateAreaId);
        assertThat(inserted).isEqualTo(3);
    }

    // ---------------------------------------------------------------- cenário completo

    /**
     * Calcula os dias em sequência (201), consulta cada dia, lista, reprocessa a partir do primeiro dia e, em cada
     * etapa, confere o corpo da resposta e a linha gravada.
     */
    private void runScenario(String name, String system, int tr, List<Exp> days) throws Exception {
        Setup s = setUp(name, tr, system);
        for (int i = 0; i < days.size(); i++) {
            registerDay(s.areaId(), APR_15.plusDays(i));
        }

        // cálculo (201)
        for (int i = 0; i < days.size(); i++) {
            LocalDate date = APR_15.plusDays(i);
            String json = calculate(s.areaId(), date);
            assertBody(JsonPath.parse(json), "$", date, system, days.get(i));
            assertRow(persisted(s.areaId(), date), days.get(i), system, 1);
        }

        // consulta de um dia e listagem
        assertReadSurfaces(s, system, days);

        // reprocessamento: devolve as novas revisões e a revisão corrente passa a ser a 2
        String reprocessJson = mvc.perform(post(base(s.areaId()) + "/reprocess")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"" + APR_15 + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        DocumentContext reprocessed = JsonPath.parse(reprocessJson);
        assertThat((Integer) reprocessed.read("$.length()")).isEqualTo(days.size());
        for (int i = 0; i < days.size(); i++) {
            LocalDate date = LocalDate.parse(reprocessed.read("$[" + i + "].date"));
            int index = (int) java.time.temporal.ChronoUnit.DAYS.between(APR_15, date);
            assertThat((Integer) reprocessed.read("$[" + i + "].control.revision")).isEqualTo(2);
            assertBody(reprocessed, "$[" + i + "]", date, system, days.get(index));
        }
        for (int i = 0; i < days.size(); i++) {
            LocalDate date = APR_15.plusDays(i);
            assertRow(persisted(s.areaId(), date), days.get(i), system, 2);
            assertRow(revisionRow(s.areaId(), date, 1), days.get(i), system, 1);
        }

        // as mesmas leituras depois do reprocessamento
        assertReadSurfaces(s, system, days);
    }

    private void assertReadSurfaces(Setup s, String system, List<Exp> days) throws Exception {
        for (int i = 0; i < days.size(); i++) {
            LocalDate date = APR_15.plusDays(i);
            assertBody(JsonPath.parse(getBody(base(s.areaId()) + "/" + date)), "$", date, system, days.get(i));
        }
        DocumentContext list = JsonPath.parse(getBody(base(s.areaId())));
        assertThat((Integer) list.read("$.content.length()")).isEqualTo(days.size());
        for (int i = 0; i < days.size(); i++) {
            LocalDate date = LocalDate.parse(list.read("$.content[" + i + "].date"));
            int index = (int) java.time.temporal.ChronoUnit.DAYS.between(APR_15, date);
            assertBody(list, "$.content[" + i + "]", date, system, days.get(index));
        }
    }

    /** Confere o corpo de um balanço: DH, recomendação, operatingTime, pivotTiming e inputs.irrigationSystem. */
    private void assertBody(DocumentContext json, String p, LocalDate date, String system, Exp e) {
        assertThat((String) json.read(p + ".date")).isEqualTo(date.toString());
        assertThat((String) json.read(p + ".control.methodologyVersion")).isEqualTo("5.0");
        assertThat((String) json.read(p + ".inputs.irrigationSystem")).as("irrigationSystem de %s", date)
                .isEqualTo(system);
        assertThat(dec(json, p + ".results.waterDeficitMm")).as("DH de %s", date).isEqualByComparingTo(e.dh());
        assertThat((Boolean) json.read(p + ".results.irrigationRecommended")).as("recomendação de %s", date)
                .isEqualTo(e.recommended());

        BigDecimal hours = e.recommended() ? new BigDecimal(e.hours()) : BigDecimal.ZERO;
        assertThat(dec(json, p + ".results.operatingTime.hours")).as("operatingTime de %s", date)
                .isEqualByComparingTo(hours);
        if ("74.4".equals(e.hours())) { // 74,40 h = 74 h e 24 min
            assertThat((Integer) json.read(p + ".results.operatingTime.wholeHours")).isEqualTo(74);
            assertThat((Integer) json.read(p + ".results.operatingTime.minutes")).isEqualTo(24);
        }

        if (e.status() == null) {
            assertThat((Object) json.read(p + ".results.pivotTiming")).as("pivotTiming de %s", date).isNull();
        } else {
            assertThat((String) json.read(p + ".results.pivotTiming.status")).isEqualTo(e.status());
            assertThat((Integer) json.read(p + ".results.pivotTiming.speedPercent")).isEqualTo(e.speed());
            assertThat(dec(json, p + ".results.pivotTiming.depthMm")).isEqualByComparingTo(e.depth());
            assertThat(dec(json, p + ".results.pivotTiming.lapTimeHours")).isEqualByComparingTo(e.lap());
            // o tempo de funcionamento é o tempo de uma volta
            assertThat(dec(json, p + ".results.operatingTime.hours")).isEqualByComparingTo(e.lap());
        }
    }

    /** Confere as colunas gravadas de uma linha. */
    private void assertRow(Map<String, Object> db, Exp e, String system, int revision) {
        assertThat(db.get("revision")).isEqualTo(revision);
        assertThat(db.get("methodology_version")).isEqualTo("5.0");
        assertThat(db.get("irrigation_system")).isEqualTo(system);
        assertThat((BigDecimal) db.get("water_deficit_mm")).isEqualByComparingTo(e.dh());
        assertThat(db.get("irrigation_recommended")).isEqualTo(e.recommended());
        assertThat((BigDecimal) db.get("operating_time_hours"))
                .isEqualByComparingTo(e.recommended() ? new BigDecimal(e.hours()) : BigDecimal.ZERO);
        if (e.status() == null) {
            assertThat(db.get("pivot_timing_status")).isNull();
            assertThat(db.get("pivot_speed_percent")).isNull();
            assertThat(db.get("pivot_depth_mm")).isNull();
            assertThat(db.get("pivot_lap_time_hours")).isNull();
        } else {
            assertThat(db.get("pivot_timing_status")).isEqualTo(e.status());
            assertThat(db.get("pivot_speed_percent")).isEqualTo(e.speed());
            assertThat((BigDecimal) db.get("pivot_depth_mm")).isEqualByComparingTo(e.depth());
            assertThat((BigDecimal) db.get("pivot_lap_time_hours")).isEqualByComparingTo(e.lap());
        }
    }

    // ---------------------------------------------------------------- auxiliares

    private static String base(UUID areaId) {
        return "/api/v1/areas/" + areaId + "/water-balance";
    }

    private String getBody(String url) throws Exception {
        return mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }

    private String calculate(UUID areaId, LocalDate date) throws Exception {
        return mvc.perform(post(base(areaId) + "/calculate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + date + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }

    private static BigDecimal dec(DocumentContext json, String path) {
        return new BigDecimal(json.read(path).toString());
    }

    private Map<String, Object> persisted(UUID areaId, LocalDate date) {
        return jdbc.queryForMap("SELECT * FROM daily_water_balance WHERE area_id = ? AND balance_date = ? "
                + "AND is_current", areaId, Date.valueOf(date));
    }

    private Map<String, Object> revisionRow(UUID areaId, LocalDate date, int revision) {
        return jdbc.queryForMap("SELECT * FROM daily_water_balance WHERE area_id = ? AND balance_date = ? "
                + "AND revision = ?", areaId, Date.valueOf(date), revision);
    }

    /** Solo, cultura, área e plano iniciando em 15/04/2026, com os dados comuns. */
    private Setup setUp(String name, int tr, String system) throws Exception {
        UUID soilId = create("/api/v1/soil-profiles", "{\"soilType\":\"Solo " + name + "\","
                + "\"fieldCapacityGravimetricPct\":30,\"permanentWiltingPointGravimetricPct\":20,"
                + "\"bulkDensity\":1.0}");
        UUID cropId = create("/api/v1/crops", "{\"name\":\"Cultura " + name + "\",\"kc\":1.0,\"rootDepthMm\":400}");
        UUID areaId = create("/api/v1/areas", "{\"name\":\"" + name + "\"}");
        UUID planId = create("/api/v1/areas/" + areaId + "/management-plans",
                "{\"cropId\":\"" + cropId + "\",\"soilProfileId\":\"" + soilId + "\",\"startDate\":\"" + APR_15
                        + "\",\"fFactor\":0.50,\"sprinklerRateMmPerHour\":5,\"minIrrigationIntervalDays\":" + tr
                        + ",\"irrigationSystem\":\"" + system + "\",\"endDate\":\"2999-12-31\",\"active\":true}");
        return new Setup(areaId, cropId, soilId, planId);
    }

    /** ETP = 8 mm, P = 0 e IM = 0 (dados comuns). */
    private void registerDay(UUID areaId, LocalDate date) throws Exception {
        mvc.perform(post("/api/v1/areas/" + areaId + "/daily-weather").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + date + "\",\"etpMm\":8,\"precipitationMm\":0}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/areas/" + areaId + "/manual-irrigation").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + date + "\",\"manualIrrigationMm\":0}"))
                .andExpect(status().isOk());
    }

    private UUID create(String path, String body) throws Exception {
        MvcResult result = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
    }
}
