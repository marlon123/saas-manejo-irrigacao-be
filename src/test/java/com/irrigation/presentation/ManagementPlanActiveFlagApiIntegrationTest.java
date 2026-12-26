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
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Plano ativo por flag via HTTP sobre o PostgreSQL real (spec water-balance-plan-chain-independence,
 * Requisito 4): {@code active} e {@code endDate} obrigatórios no POST e no PUT, um único plano ativo por área
 * (422), sobreposição de períodos permitida e {@code active} na resposta.
 */
class ManagementPlanActiveFlagApiIntegrationTest extends PostgresIntegrationTest {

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
        soilId = create("/api/v1/soil-profiles", "{\"soilType\":\"Solo Ativo\","
                + "\"fieldCapacityGravimetricPct\":30,\"permanentWiltingPointGravimetricPct\":15,"
                + "\"bulkDensity\":1.2}");
        cropId = create("/api/v1/crops", "{\"name\":\"Cultura Ativo\",\"kc\":0.8,\"rootDepthMm\":400}");
        areaId = create("/api/v1/areas", "{\"name\":\"Área Ativo\"}");
    }

    private String plansUrl() {
        return "/api/v1/areas/" + areaId + "/management-plans";
    }

    /** {@code end} e {@code active} são trechos JSON; {@code null} omite o campo. */
    private String body(String start, String end, String active) {
        return "{\"cropId\":\"" + cropId + "\",\"soilProfileId\":\"" + soilId + "\",\"startDate\":\"" + start + "\""
                + (end == null ? "" : ",\"endDate\":\"" + end + "\"")
                + ",\"fFactor\":0.50,\"sprinklerRateMmPerHour\":6,\"minIrrigationIntervalDays\":4,"
                + "\"irrigationSystem\":\"SPRINKLER\""
                + (active == null ? "" : ",\"active\":" + active) + "}";
    }

    private Boolean activeInDb(UUID planId) {
        return jdbc.queryForObject("SELECT active FROM management_plans WHERE id = ?", Boolean.class, planId);
    }

    @Test
    void createAndUpdateRequireEndDateAndActive() throws Exception {
        registerCatalog();
        mvc.perform(post(plansUrl()).contentType(MediaType.APPLICATION_JSON).content(body("2026-11-01", null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[*].field", containsInAnyOrder("endDate", "active")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM management_plans WHERE area_id = ?", Integer.class,
                areaId)).isZero();

        UUID planId = create(plansUrl(), body("2026-11-01", "2026-11-30", "true"));
        mvc.perform(put(plansUrl() + "/" + planId).contentType(MediaType.APPLICATION_JSON)
                        .content(body("2026-11-01", null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[*].field", containsInAnyOrder("endDate", "active")));
        assertThat(activeInDb(planId)).isTrue();
    }

    @Test
    void secondActivePlanIs422AndOverlappingInactivePlanIsAccepted() throws Exception {
        registerCatalog();
        UUID active = create(plansUrl(), body("2026-11-01", "2026-12-31", "true"));
        mvc.perform(get(plansUrl() + "/" + active)).andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.endDate").value("2026-12-31"));

        mvc.perform(post(plansUrl()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("2026-12-01", "2027-01-31", "true")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail", containsString(active.toString())));

        UUID inactive = create(plansUrl(), body("2026-12-01", "2027-01-31", "false"));
        assertThat(activeInDb(inactive)).isFalse();

        // ativar o inativo enquanto o outro está ativo: 422, sem mudança
        mvc.perform(put(plansUrl() + "/" + inactive).contentType(MediaType.APPLICATION_JSON)
                        .content(body("2026-12-01", "2027-01-31", "true")))
                .andExpect(status().isUnprocessableEntity());
        assertThat(activeInDb(inactive)).isFalse();

        // desativar o atual e ativar o outro
        mvc.perform(put(plansUrl() + "/" + active).contentType(MediaType.APPLICATION_JSON)
                        .content(body("2026-11-01", "2026-12-31", "false")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        mvc.perform(put(plansUrl() + "/" + inactive).contentType(MediaType.APPLICATION_JSON)
                        .content(body("2026-12-01", "2027-01-31", "true")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));
        assertThat(activeInDb(active)).isFalse();
        assertThat(activeInDb(inactive)).isTrue();
    }

    @Test
    void endDateBeforeStartDateIs400() throws Exception {
        registerCatalog();
        mvc.perform(post(plansUrl()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("2026-11-10", "2026-11-09", "true")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].field").value("endDate"));
    }
}
