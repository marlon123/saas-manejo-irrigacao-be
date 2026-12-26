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
 * Sistema de irrigação ({@code irrigationSystem}) no plano de manejo, via HTTP sobre o PostgreSQL real: ida e
 * volta de SPRINKLER e CENTER_PIVOT na criação, atualização, consulta e listagem; 400 com {@code violations[]}
 * no campo {@code irrigationSystem} para ausência, valor inválido (DRIP, minúsculas) e combinação com outra
 * violação (TR ausente); e troca do sistema com balanços já gravados.
 */
class ManagementPlanIrrigationSystemApiIntegrationTest extends PostgresIntegrationTest {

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
        soilId = create("/api/v1/soil-profiles", "{\"soilType\":\"Solo IS\","
                + "\"fieldCapacityGravimetricPct\":30,\"permanentWiltingPointGravimetricPct\":20,"
                + "\"bulkDensity\":1.0}");
        cropId = create("/api/v1/crops", "{\"name\":\"Cultura IS\",\"kc\":1.0,\"rootDepthMm\":400}");
        areaId = create("/api/v1/areas", "{\"name\":\"Área IS\"}");
    }

    /** {@code system} é o trecho JSON do valor, ou {@code null} para omitir o campo; {@code tr} idem. */
    private String body(String system, String tr) {
        return "{\"cropId\":\"" + cropId + "\",\"soilProfileId\":\"" + soilId + "\",\"startDate\":\"2026-11-01\","
                + "\"fFactor\":0.50,\"sprinklerRateMmPerHour\":6"
                + (tr == null ? "" : ",\"minIrrigationIntervalDays\":" + tr)
                + (system == null ? "" : ",\"irrigationSystem\":" + system)
                + ",\"endDate\":\"2999-12-31\",\"active\":true}";
    }

    private String body(String system) {
        return body(system, "3");
    }

    private String plansUrl() {
        return "/api/v1/areas/" + areaId + "/management-plans";
    }

    private int plansInDb() {
        return jdbc.queryForObject("SELECT count(*) FROM management_plans", Integer.class);
    }

    private String systemInDb(UUID planId) {
        return jdbc.queryForObject("SELECT irrigation_system FROM management_plans WHERE id = ?",
                String.class, planId);
    }

    @Test
    void createStoresEachSystemAndEveryReadReturnsIt() throws Exception {
        registerCatalog();

        UUID sprinkler = create(plansUrl(), "{\"cropId\":\"" + cropId + "\",\"soilProfileId\":\"" + soilId
                + "\",\"startDate\":\"2026-11-01\",\"endDate\":\"2026-11-30\",\"fFactor\":0.50,"
                + "\"sprinklerRateMmPerHour\":6,\"minIrrigationIntervalDays\":3,"
                + "\"irrigationSystem\":\"SPRINKLER\",\"active\":false}");
        UUID pivot = create(plansUrl(), body("\"CENTER_PIVOT\"").replace("2026-11-01", "2026-12-01"));

        assertThat(systemInDb(sprinkler)).isEqualTo("SPRINKLER");
        assertThat(systemInDb(pivot)).isEqualTo("CENTER_PIVOT");
        mvc.perform(get(plansUrl() + "/" + sprinkler)).andExpect(status().isOk())
                .andExpect(jsonPath("$.irrigationSystem").value("SPRINKLER"));
        mvc.perform(get(plansUrl() + "/" + pivot)).andExpect(status().isOk())
                .andExpect(jsonPath("$.irrigationSystem").value("CENTER_PIVOT"));
        mvc.perform(get(plansUrl())).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id=='" + sprinkler + "')].irrigationSystem").value("SPRINKLER"))
                .andExpect(jsonPath("$[?(@.id=='" + pivot + "')].irrigationSystem").value("CENTER_PIVOT"));
    }

    @Test
    void updateSwitchesTheSystemInBothDirections() throws Exception {
        registerCatalog();
        UUID planId = create(plansUrl(), body("\"SPRINKLER\""));

        mvc.perform(put(plansUrl() + "/" + planId).contentType(MediaType.APPLICATION_JSON)
                        .content(body("\"CENTER_PIVOT\"")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.irrigationSystem").value("CENTER_PIVOT"));
        assertThat(systemInDb(planId)).isEqualTo("CENTER_PIVOT");
        mvc.perform(get(plansUrl() + "/" + planId)).andExpect(jsonPath("$.irrigationSystem").value("CENTER_PIVOT"));

        mvc.perform(put(plansUrl() + "/" + planId).contentType(MediaType.APPLICATION_JSON)
                        .content(body("\"SPRINKLER\"")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.irrigationSystem").value("SPRINKLER"));
        assertThat(systemInDb(planId)).isEqualTo("SPRINKLER");
    }

    @Test
    void createRejectsMissingOrInvalidSystemWith400AndPersistsNothing() throws Exception {
        registerCatalog();

        for (String invalid : new String[]{null, "\"DRIP\"", "\"sprinkler\"", "\"center_pivot\"", "\"\"", "null"}) {
            mvc.perform(post(plansUrl()).contentType(MediaType.APPLICATION_JSON).content(body(invalid)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations[?(@.field=='irrigationSystem')]").isNotEmpty());
        }
        assertThat(plansInDb()).isZero();
    }

    @Test
    void updateRejectsMissingOrInvalidSystemWith400AndKeepsThePlan() throws Exception {
        registerCatalog();
        UUID planId = create(plansUrl(), body("\"CENTER_PIVOT\""));

        for (String invalid : new String[]{null, "\"DRIP\"", "\"sprinkler\"", "\"center_pivot\"", "\"\"", "null"}) {
            mvc.perform(put(plansUrl() + "/" + planId).contentType(MediaType.APPLICATION_JSON)
                            .content(body(invalid)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations[?(@.field=='irrigationSystem')]").isNotEmpty());
        }

        assertThat(systemInDb(planId)).isEqualTo("CENTER_PIVOT");
        mvc.perform(get(plansUrl() + "/" + planId)).andExpect(jsonPath("$.irrigationSystem").value("CENTER_PIVOT"));
    }

    @Test
    void systemViolationIsAccumulatedWithOtherViolations() throws Exception {
        registerCatalog();

        // TR ausente e sistema inválido, na criação e na atualização
        mvc.perform(post(plansUrl()).contentType(MediaType.APPLICATION_JSON).content(body("\"DRIP\"", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[?(@.field=='irrigationSystem')]").isNotEmpty())
                .andExpect(jsonPath("$.violations[?(@.field=='minIrrigationIntervalDays')]").isNotEmpty());
        assertThat(plansInDb()).isZero();

        UUID planId = create(plansUrl(), body("\"SPRINKLER\""));
        mvc.perform(put(plansUrl() + "/" + planId).contentType(MediaType.APPLICATION_JSON)
                        .content(body(null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[?(@.field=='irrigationSystem')]").isNotEmpty())
                .andExpect(jsonPath("$.violations[?(@.field=='minIrrigationIntervalDays')]").isNotEmpty());
        assertThat(systemInDb(planId)).isEqualTo("SPRINKLER");
    }

    @Test
    void switchingTheSystemWithRecordedBalancesIsNotRefused() throws Exception {
        registerCatalog();
        UUID planId = create(plansUrl(), body("\"SPRINKLER\""));
        mvc.perform(post("/api/v1/areas/" + areaId + "/daily-weather").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2026-11-01\",\"etpMm\":8,\"precipitationMm\":0}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/areas/" + areaId + "/manual-irrigation").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2026-11-01\",\"manualIrrigationMm\":0}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/areas/" + areaId + "/water-balance/calculate")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2026-11-01\"}"))
                .andExpect(status().isCreated());
        int balances = jdbc.queryForObject("SELECT count(*) FROM daily_water_balance WHERE area_id = ?",
                Integer.class, areaId);
        assertThat(balances).isEqualTo(1);

        mvc.perform(put(plansUrl() + "/" + planId).contentType(MediaType.APPLICATION_JSON)
                        .content(body("\"CENTER_PIVOT\"")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.irrigationSystem").value("CENTER_PIVOT"));

        assertThat(systemInDb(planId)).isEqualTo("CENTER_PIVOT");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_water_balance WHERE area_id = ?",
                Integer.class, areaId)).isEqualTo(balances);
    }
}
