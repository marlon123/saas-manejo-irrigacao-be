package com.irrigation.presentation;

import com.irrigation.support.PostgresIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Taxa do aspersor opcional no plano de pivô central, via HTTP sobre o PostgreSQL real (spec
 * water-balance-plan-chain-independence, Requisito 9, V13).
 *
 * <p>Dados: CC = 30 %, PMP = 20 %, D = 1,00, Z = 400 mm (CAD x F = 20 mm), Kc = 1,0, ETP = 8 mm, P = 0, IM = 0 e
 * TR = 1. Dia 1: DH = 8, recomendado; no pivô, linha de 25 %, 8,8 mm e 29,76 h.
 */
class PivotWithoutSprinklerRateApiIntegrationTest extends PostgresIntegrationTest {

    private static final LocalDate DAY_1 = LocalDate.of(2026, 4, 15);

    @Autowired
    MockMvc mvc;

    private UUID areaId;
    private UUID cropId;
    private UUID soilId;

    @Test
    void centerPivotPlanWithoutRateIsCreatedCalculatedAndReprocessed() throws Exception {
        setUp("Pivô sem taxa");
        MvcResult created = mvc.perform(post(plansUrl()).contentType(MediaType.APPLICATION_JSON)
                        .content(planBody(null, "CENTER_PIVOT")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sprinklerRateMmPerHour").value(nullValue()))
                .andReturn();
        UUID planId = UUID.fromString(JsonPath.read(body(created), "$.id"));
        assertThat(jdbc.queryForObject("SELECT sprinkler_rate_mm_h FROM management_plans WHERE id = ?",
                BigDecimal.class, planId)).isNull();

        registerDay(DAY_1);
        String json = body(mvc.perform(post(base() + "/calculate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + DAY_1 + "\"}"))
                .andExpect(status().isCreated()).andReturn());
        assertThat((Object) JsonPath.read(json, "$.inputs.sprinklerRateMmPerHour")).isNull();
        assertThat((Boolean) JsonPath.read(json, "$.results.irrigationRecommended")).isTrue();
        assertThat((String) JsonPath.read(json, "$.results.pivotTiming.status")).isEqualTo("CONFIGURATION_FOUND");
        assertThat(new BigDecimal(JsonPath.read(json, "$.results.operatingTime.hours").toString()))
                .isEqualByComparingTo("29.76");
        assertThat(persisted(DAY_1).get("sprinkler_rate_mm_h")).isNull();

        mvc.perform(post(base() + "/reprocess").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + DAY_1 + "\"}"))
                .andExpect(status().isOk());
        Map<String, Object> row = persisted(DAY_1);
        assertThat(row.get("revision")).isEqualTo(2);
        assertThat(row.get("sprinkler_rate_mm_h")).isNull();
        assertThat((BigDecimal) row.get("operating_time_hours")).isEqualByComparingTo("29.76");

        // trocar para aspersor sem informar a taxa: 400 e o plano continua pivô
        mvc.perform(put(plansUrl() + "/" + planId).contentType(MediaType.APPLICATION_JSON)
                        .content(planBody(null, "SPRINKLER")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[*].field", contains("sprinklerRateMmPerHour")));
        assertThat(jdbc.queryForObject("SELECT irrigation_system FROM management_plans WHERE id = ?",
                String.class, planId)).isEqualTo("CENTER_PIVOT");
    }

    @Test
    void sprinklerPlanWithoutRateIs400() throws Exception {
        setUp("Aspersor sem taxa");
        mvc.perform(post(plansUrl()).contentType(MediaType.APPLICATION_JSON).content(planBody(null, "SPRINKLER")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[*].field", contains("sprinklerRateMmPerHour")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM management_plans WHERE area_id = ?", Integer.class,
                areaId)).isZero();
    }

    @Test
    void databaseRefusesASprinklerPlanWithoutRate() throws Exception {
        setUp("Banco sem taxa");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO management_plans (area_id, crop_id, soil_profile_id, "
                        + "start_date, end_date, f_factor, min_irrigation_interval_days, irrigation_system, active) "
                        + "VALUES (?, ?, ?, '2026-01-01', '2026-01-31', 0.5, 4, 'SPRINKLER', false)",
                areaId, cropId, soilId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_management_plans_sprinkler_rate_required");
    }

    // ---------------------------------------------------------------- auxiliares

    private void setUp(String name) throws Exception {
        soilId = create("/api/v1/soil-profiles", "{\"soilType\":\"Solo " + name + "\","
                + "\"fieldCapacityGravimetricPct\":30,\"permanentWiltingPointGravimetricPct\":20,"
                + "\"bulkDensity\":1.0}");
        cropId = create("/api/v1/crops", "{\"name\":\"Cultura " + name + "\",\"kc\":1.0,\"rootDepthMm\":400}");
        areaId = create("/api/v1/areas", "{\"name\":\"" + name + "\"}");
    }

    private String plansUrl() {
        return "/api/v1/areas/" + areaId + "/management-plans";
    }

    private String base() {
        return "/api/v1/areas/" + areaId + "/water-balance";
    }

    /** {@code rate} nulo omite o campo. */
    private String planBody(String rate, String system) {
        return "{\"cropId\":\"" + cropId + "\",\"soilProfileId\":\"" + soilId + "\",\"startDate\":\"" + DAY_1
                + "\",\"endDate\":\"2026-05-15\",\"active\":true,\"fFactor\":0.50,"
                + (rate == null ? "" : "\"sprinklerRateMmPerHour\":" + rate + ",")
                + "\"minIrrigationIntervalDays\":1,\"irrigationSystem\":\"" + system + "\"}";
    }

    private void registerDay(LocalDate date) throws Exception {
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

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private Map<String, Object> persisted(LocalDate date) {
        return jdbc.queryForMap("SELECT * FROM daily_water_balance WHERE area_id = ? AND balance_date = ? "
                + "AND is_current", areaId, Date.valueOf(date));
    }
}
