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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Ciclo de vida HTTP dos Cenários A e B do módulo de balanço hídrico (seção 6 do requirements.md),
 * sobre o PostgreSQL real e o contexto completo do Spring.
 *
 * <p>Cada linha da tabela é conferida duas vezes: na resposta, arredondada (mm com 2 casas e horas com
 * 4 casas), e na tabela {@code daily_water_balance}, sem arredondamento (comparação por
 * {@code compareTo}). Cobre os Req 7, 8, 9, 10, 14 e 15.
 *
 * <p>As datas são fixas e passadas em relação ao relógio do contexto.
 */
class WaterBalanceCycleApiIntegrationTest extends PostgresIntegrationTest {

    private static final LocalDate DAY_1 = LocalDate.of(2026, 11, 1);

    @Autowired
    MockMvc mvc;

    /** Uma linha da tabela do cenário: entradas e valores esperados. */
    private record Row(int day, String etp, String p, String im, String etc, String afdi, String afdf,
                       String deficit, boolean recommended, String reason, String hoursPersisted,
                       String hoursShown, int wholeHours, int minutes) {
    }

    // Cenario A (F = 0,50, TR = 4), metodologia 3.0. Dias 1 a 7. Op2 = CAD x F = 36. Recomenda quando
    // DH >= 3 x TR = 12: dias 3 (13), 6 (12) e 7 (12). LA = IM + DH quando recomendado e alimenta o Op3 do
    // dia seguinte (o LA 18 do dia 3 leva o dia 4 de volta ao teto de 36).
    private static final List<Row> SCENARIO_A = List.of(
            new Row(1, "5.00", "0", "0", "4", "36", "32", "4", false, null, "0", "0.0000", 0, 0),
            new Row(2, "6.25", "0", "0", "5", "32", "27", "9", false, null, "0", "0.0000", 0, 0),
            new Row(3, "7.50", "2", "5", "6", "27", "23", "13", true, null, "2.1666666667", "2.1667", 2, 10),
            new Row(4, "6.25", "0", "0", "5", "23", "36", "0", false, null, "0", "0.0000", 0, 0),
            new Row(5, "10.00", "0", "12", "8", "36", "28", "8", false, null, "0", "0.0000", 0, 0),
            new Row(6, "5.00", "0", "0", "4", "28", "24", "12", true, null, "2", "2.0000", 2, 0),
            new Row(7, "15.00", "0", "0", "12", "24", "24", "12", true, null, "2", "2.0000", 2, 0));

    /** LA esperada por dia do Cenário A: IM + DH quando recomendado; senão 0. */
    private static final List<String> SCENARIO_A_LA = List.of("0", "0", "18", "0", "0", "12", "12");

    // ---------------------------------------------------------------- Cenário A

    @Test
    void scenarioAEvolvesSevenDaysMatchingTheTableAndPersistingUnrounded() throws Exception {
        UUID areaId = setUpArea("Cenário A", "0.50");
        for (Row row : SCENARIO_A) {
            registerDay(areaId, row);
        }

        for (Row row : SCENARIO_A) {
            LocalDate date = DAY_1.plusDays(row.day() - 1);
            MvcResult result = mvc.perform(post("/api/v1/areas/" + areaId + "/water-balance/calculate")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"date\":\"" + date + "\"}"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.date").value(date.toString()))
                    .andReturn();
            assertCalculatedDay(result.getResponse().getContentAsString(), row);
        }

        // valores persistidos, sem arredondamento
        for (Row row : SCENARIO_A) {
            Map<String, Object> db = persisted(areaId, DAY_1.plusDays(row.day() - 1));
            assertThat((BigDecimal) db.get("cad_mm")).isEqualByComparingTo("72");
            assertThat((BigDecimal) db.get("etc_mm")).isEqualByComparingTo(row.etc());
            assertThat((BigDecimal) db.get("afd_initial_mm")).isEqualByComparingTo(row.afdi());
            assertThat((BigDecimal) db.get("afd_final_mm")).isEqualByComparingTo(row.afdf());
            assertThat((BigDecimal) db.get("water_deficit_mm")).isEqualByComparingTo(row.deficit());
            assertThat(db.get("irrigation_recommended")).isEqualTo(row.recommended());
            assertThat(db.get("no_recommendation_reason")).isEqualTo(row.reason());
            assertThat((BigDecimal) db.get("applied_depth"))
                    .isEqualByComparingTo(SCENARIO_A_LA.get(row.day() - 1));
            assertThat(db.get("first_day_of_first_plan")).isEqualTo(row.day() == 1);
            assertThat(db.get("days_since_reference")).isNull();
            assertThat((BigDecimal) db.get("operating_time_hours")).isEqualByComparingTo(row.hoursPersisted());
            assertThat(db.get("cycle_day")).isEqualTo(row.day());
            assertThat(db.get("revision")).isEqualTo(1);
            assertThat(db.get("is_current")).isEqualTo(true);
            assertThat((BigDecimal) db.get("field_capacity_pct")).isEqualByComparingTo("30");
            assertThat((BigDecimal) db.get("wilting_point_pct")).isEqualByComparingTo("15");
            assertThat((BigDecimal) db.get("bulk_density_g_cm3")).isEqualByComparingTo("1.2");
            assertThat((BigDecimal) db.get("root_depth_mm")).isEqualByComparingTo("400");
            assertThat((BigDecimal) db.get("kc")).isEqualByComparingTo("0.8");
            assertThat((BigDecimal) db.get("f_factor")).isEqualByComparingTo("0.5");
            assertThat((BigDecimal) db.get("sprinkler_rate_mm_h")).isEqualByComparingTo("6");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_water_balance WHERE area_id = ?",
                Integer.class, areaId)).isEqualTo(7);
    }

    @Test
    void scenarioAQueriesByPeriodWithPaginationAndByDate() throws Exception {
        UUID areaId = setUpArea("Cenário A consultas", "0.50");
        for (Row row : SCENARIO_A) {
            registerDay(areaId, row);
            calculate(areaId, DAY_1.plusDays(row.day() - 1));
        }
        String base = "/api/v1/areas/" + areaId + "/water-balance";

        // todos os dias, em uma página
        mvc.perform(get(base))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(7))
                .andExpect(jsonPath("$.content.length()").value(7))
                .andExpect(jsonPath("$.content[0].date").value("2026-11-01"))
                .andExpect(jsonPath("$.content[6].date").value("2026-11-07"));

        // período inclusivo de 2026-11-02 a 2026-11-04
        mvc.perform(get(base).param("from", "2026-11-02").param("to", "2026-11-04"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].date").value("2026-11-02"))
                .andExpect(jsonPath("$.content[2].date").value("2026-11-04"));

        // paginação: página 1 de tamanho 3 traz os dias 4 a 6
        mvc.perform(get(base).param("page", "1").param("size", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(3))
                .andExpect(jsonPath("$.totalElements").value(7))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.content.length()").value(3))
                .andExpect(jsonPath("$.content[0].date").value("2026-11-04"))
                .andExpect(jsonPath("$.content[2].date").value("2026-11-06"));

        // por data: confere a linha do dia 7 (DH = 12 mm, recomendado: 12 >= 3 x TR)
        Row day7 = SCENARIO_A.get(6);
        MvcResult byDate = mvc.perform(get(base + "/2026-11-07")).andExpect(status().isOk()).andReturn();
        assertCalculatedDay(byDate.getResponse().getContentAsString(), day7);

        // data sem balanço: 404
        mvc.perform(get(base + "/2026-11-08")).andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- Cenário B

    @Test
    void scenarioBKeepsAfdFinalAboveCadAndUsesItTheNextDay() throws Exception {
        UUID areaId = setUpArea("Cenário B", "0.90");
        // dia 1: Op1 = 64,8 + 20 − 4 = 80,8 > AFDi, então AFDf = AFDi = 64,8 e DH = 0
        Row day1 = new Row(1, "5.00", "20", "0", "4", "64.8", "64.8", "0", false,
                null, "0", "0.0000", 0, 0);
        // dia 2: Op1 = 64,8 − 4 = 60,8 <= Op2 (64,8); DH = 4 < 3 x TR (12): sem recomendação
        Row day2 = new Row(2, "5.00", "0", "0", "4", "64.8", "60.8", "4", false,
                null, "0", "0.0000", 0, 0);
        registerDay(areaId, day1);
        registerDay(areaId, day2);

        MvcResult r1 = calculate(areaId, DAY_1);
        assertCalculatedDay(r1.getResponse().getContentAsString(), day1);
        MvcResult r2 = calculate(areaId, DAY_1.plusDays(1));
        assertCalculatedDay(r2.getResponse().getContentAsString(), day2);

        // AFDf do dia 1 é limitada a AFDi (64,8): o teto do primeiro dia impede 80,8
        Map<String, Object> db1 = persisted(areaId, DAY_1);
        assertThat((BigDecimal) db1.get("cad_mm")).isEqualByComparingTo("72");
        assertThat((BigDecimal) db1.get("afd_initial_mm")).isEqualByComparingTo("64.8");
        assertThat((BigDecimal) db1.get("afd_final_mm")).isEqualByComparingTo("64.8");
        assertThat((BigDecimal) db1.get("afd_final_mm")).isLessThan((BigDecimal) db1.get("cad_mm"));
        assertThat((BigDecimal) db1.get("water_deficit_mm")).isEqualByComparingTo("0");

        Map<String, Object> db2 = persisted(areaId, DAY_1.plusDays(1));
        assertThat((BigDecimal) db2.get("afd_initial_mm")).isEqualByComparingTo("64.8");
        assertThat((BigDecimal) db2.get("afd_final_mm")).isEqualByComparingTo("60.8");
        // DH = CAD x F (64,8) - AFDf (60,8) = 4 a partir do cycleDay = 2: abaixo de 3 x TR, sem recomendacao
        assertThat((BigDecimal) db2.get("water_deficit_mm")).isEqualByComparingTo("4");
        assertThat((BigDecimal) db2.get("applied_depth")).isEqualByComparingTo("0");
        assertThat((BigDecimal) db2.get("operating_time_hours")).isEqualByComparingTo("0");
        assertThat(db2.get("irrigation_recommended")).isEqualTo(false);
        assertThat((BigDecimal) db2.get("f_factor")).isEqualByComparingTo("0.9");
    }

    // ---------------------------------------------------------------- auxiliares

    /** Confere a resposta de um dia: valores arredondados (mm com 2 casas, horas com 4). */
    private static void assertCalculatedDay(String json, Row row) {
        assertThat(dec(json, "$.results.cadMm")).isEqualByComparingTo("72");
        assertThat(dec(json, "$.results.etcMm")).isEqualByComparingTo(row.etc());
        assertThat(dec(json, "$.results.afdInitialMm")).isEqualByComparingTo(row.afdi());
        assertThat(dec(json, "$.results.afdFinalMm")).isEqualByComparingTo(row.afdf());
        assertThat(dec(json, "$.results.waterDeficitMm")).isEqualByComparingTo(row.deficit());
        assertThat((Boolean) JsonPath.read(json, "$.results.irrigationRecommended")).isEqualTo(row.recommended());
        assertThat((Object) JsonPath.read(json, "$.results.noRecommendationReason")).isEqualTo(row.reason());
        assertThat(dec(json, "$.results.operatingTime.hours")).isEqualByComparingTo(row.hoursShown());
        assertThat((Integer) JsonPath.read(json, "$.results.operatingTime.wholeHours")).isEqualTo(row.wholeHours());
        assertThat((Integer) JsonPath.read(json, "$.results.operatingTime.minutes")).isEqualTo(row.minutes());
        assertThat((Integer) JsonPath.read(json, "$.control.revision")).isEqualTo(1);
        assertThat((Boolean) JsonPath.read(json, "$.control.current")).isTrue();
        assertThat((Object) JsonPath.read(json, "$.control.methodologyId")).isNotNull();

        // escalas de apresentação no texto da resposta: 2 casas em mm e 4 em horas
        assertThat(json).contains("\"afdInitialMm\":" + scaled(row.afdi(), 2));
        assertThat(json).contains("\"afdFinalMm\":" + scaled(row.afdf(), 2));
        assertThat(json).contains("\"waterDeficitMm\":" + scaled(row.deficit(), 2));
        assertThat(json).contains("\"etcMm\":" + scaled(row.etc(), 2));
        assertThat(json).contains("\"hours\":" + row.hoursShown());
    }

    private static String scaled(String value, int scale) {
        return new BigDecimal(value).setScale(scale, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    private static BigDecimal dec(String json, String path) {
        return new BigDecimal(JsonPath.read(json, path).toString());
    }

    private Map<String, Object> persisted(UUID areaId, LocalDate date) {
        return jdbc.queryForMap("SELECT * FROM daily_water_balance WHERE area_id = ? AND balance_date = ? "
                + "AND is_current", areaId, Date.valueOf(date));
    }

    private MvcResult calculate(UUID areaId, LocalDate date) throws Exception {
        return mvc.perform(post("/api/v1/areas/" + areaId + "/water-balance/calculate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + date + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
    }

    /** Cadastro mínimo (solo, cultura, área) e plano iniciando no dia 1. Retorna o id da área. */
    private UUID setUpArea(String areaName, String fFactor) throws Exception {
        UUID soilId = create("/api/v1/soil-profiles", "{\"soilType\":\"Cenário\","
                + "\"fieldCapacityGravimetricPct\":30,\"permanentWiltingPointGravimetricPct\":15,"
                + "\"bulkDensity\":1.2}");
        UUID cropId = create("/api/v1/crops", "{\"name\":\"Cultura " + areaName + "\",\"kc\":0.8,"
                + "\"rootDepthMm\":400}");
        UUID areaId = create("/api/v1/areas", "{\"name\":\"" + areaName + "\"}");
        create("/api/v1/areas/" + areaId + "/management-plans", "{\"cropId\":\"" + cropId + "\","
                + "\"soilProfileId\":\"" + soilId + "\",\"startDate\":\"" + DAY_1 + "\","
                + "\"fFactor\":" + fFactor + ",\"sprinklerRateMmPerHour\":6,\"minIrrigationIntervalDays\":4,\"irrigationSystem\":\"SPRINKLER\",\"endDate\":\"2999-12-31\",\"active\":true}");
        return areaId;
    }

    /** Registra meteorologia e Irrigação Manual do dia (data no corpo). */
    private void registerDay(UUID areaId, Row row) throws Exception {
        LocalDate date = DAY_1.plusDays(row.day() - 1);
        mvc.perform(post("/api/v1/areas/" + areaId + "/daily-weather").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + date + "\",\"etpMm\":" + row.etp()
                                + ",\"precipitationMm\":" + row.p() + "}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/areas/" + areaId + "/manual-irrigation").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + date + "\",\"manualIrrigationMm\":" + row.im() + "}"))
                .andExpect(status().isOk());
    }

    private UUID create(String path, String body) throws Exception {
        MvcResult result = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
    }
}
