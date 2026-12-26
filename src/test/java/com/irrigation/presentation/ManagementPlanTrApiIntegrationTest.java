package com.irrigation.presentation;

import com.irrigation.support.PostgresIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Intervalo mínimo de rega (TR) no plano de manejo, via HTTP sobre o PostgreSQL real: ida e volta do valor,
 * aceitação de {@code 4.0} e recusa (400, violação em {@code minIrrigationIntervalDays}, plano inalterado)
 * de 0, 11, 2.5, texto e ausência, na criação e na atualização.
 */
class ManagementPlanTrApiIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    MockMvc mvc;

    private UUID areaId;
    private UUID cropId;
    private UUID soilId;

    private UUID create(String path, String body) throws Exception {
        MvcResult result = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
    }

    private void registerCatalog() throws Exception {
        soilId = create("/api/v1/soil-profiles", "{\"soilType\":\"Solo TR\","
                + "\"fieldCapacityGravimetricPct\":30,\"permanentWiltingPointGravimetricPct\":15,"
                + "\"bulkDensity\":1.2}");
        cropId = create("/api/v1/crops", "{\"name\":\"Cultura TR\",\"kc\":0.8,\"rootDepthMm\":400}");
        areaId = create("/api/v1/areas", "{\"name\":\"Área TR\"}");
    }

    /** {@code interval} é o trecho JSON do valor, ou {@code null} para omitir o campo. */
    private String body(String interval) {
        return "{\"cropId\":\"" + cropId + "\",\"soilProfileId\":\"" + soilId + "\",\"startDate\":\"2026-11-01\","
                + "\"fFactor\":0.50,\"sprinklerRateMmPerHour\":6"
                + (interval == null ? "" : ",\"minIrrigationIntervalDays\":" + interval)
                + ",\"irrigationSystem\":\"SPRINKLER\",\"endDate\":\"2999-12-31\",\"active\":true}";
    }

    private String plansUrl() {
        return "/api/v1/areas/" + areaId + "/management-plans";
    }

    private int plansInDb() {
        return jdbc.queryForObject("SELECT count(*) FROM management_plans", Integer.class);
    }

    @Test
    void createStoresTheTrAndEveryReadReturnsIt() throws Exception {
        registerCatalog();

        UUID planId = create(plansUrl(), body("4"));

        assertThat(jdbc.queryForObject("SELECT min_irrigation_interval_days FROM management_plans WHERE id = ?",
                Integer.class, planId)).isEqualTo(4);
        mvc.perform(get(plansUrl() + "/" + planId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.minIrrigationIntervalDays").value(4));
        mvc.perform(get(plansUrl())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].minIrrigationIntervalDays").value(4));
    }

    @Test
    void createAcceptsTheBoundariesAndADecimalWithZeroFraction() throws Exception {
        registerCatalog();

        UUID planId = create(plansUrl(), body("4.0"));
        mvc.perform(get(plansUrl() + "/" + planId))
                .andExpect(jsonPath("$.minIrrigationIntervalDays").value(4));
        mvc.perform(put(plansUrl() + "/" + planId).contentType(MediaType.APPLICATION_JSON).content(body("10")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.minIrrigationIntervalDays").value(10));
        mvc.perform(put(plansUrl() + "/" + planId).contentType(MediaType.APPLICATION_JSON).content(body("1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.minIrrigationIntervalDays").value(1));
    }

    @Test
    void createRejectsInvalidTrWith400AndPersistsNothing() throws Exception {
        registerCatalog();

        for (String invalid : new String[]{"0", "11", "2.5", "\"abc\"", null}) {
            mvc.perform(post(plansUrl()).contentType(MediaType.APPLICATION_JSON).content(body(invalid)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations[?(@.field=='minIrrigationIntervalDays')]").isNotEmpty());
        }
        assertThat(plansInDb()).isZero();
    }

    @Test
    void updateRejectsInvalidTrWith400AndKeepsThePlan() throws Exception {
        registerCatalog();
        UUID planId = create(plansUrl(), body("4"));

        for (String invalid : new String[]{"0", "11", "2.5", "\"abc\"", null}) {
            mvc.perform(put(plansUrl() + "/" + planId).contentType(MediaType.APPLICATION_JSON).content(body(invalid)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations[?(@.field=='minIrrigationIntervalDays')]").isNotEmpty());
        }

        assertThat(jdbc.queryForObject("SELECT min_irrigation_interval_days FROM management_plans WHERE id = ?",
                Integer.class, planId)).isEqualTo(4);
        mvc.perform(get(plansUrl() + "/" + planId)).andExpect(jsonPath("$.minIrrigationIntervalDays").value(4));
    }

    @Test
    void trViolationIsAccumulatedWithOtherViolations() throws Exception {
        registerCatalog();

        mvc.perform(post(plansUrl()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cropId\":\"" + cropId + "\",\"soilProfileId\":\"" + soilId
                                + "\",\"startDate\":\"2026-11-01\",\"fFactor\":1.5,\"sprinklerRateMmPerHour\":6,"
                                + "\"minIrrigationIntervalDays\":0,\"irrigationSystem\":\"SPRINKLER\",\"endDate\":\"2999-12-31\",\"active\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[?(@.field=='fFactor')]").isNotEmpty())
                .andExpect(jsonPath("$.violations[?(@.field=='minIrrigationIntervalDays')]").isNotEmpty());
    }
}
