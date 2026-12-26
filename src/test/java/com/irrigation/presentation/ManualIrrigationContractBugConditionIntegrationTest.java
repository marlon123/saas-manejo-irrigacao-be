package com.irrigation.presentation;

import com.irrigation.support.PostgresIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Teste exploratório da renomeação IR para IM e I para DH (Fase 8, Property 1: Bug Condition).
 *
 * <p>Afirma o contrato <strong>novo</strong> (IM, Irrigação Manual, como entrada; DH, Déficit Hídrico,
 * como resultado). Deve falhar enquanto o código ainda expõe os nomes antigos. Depois da renomeação
 * (tarefa 6.6) passa a ser teste de regressão permanente.
 *
 * <p>Mapeamento: IR vira IM ({@code /manual-irrigation}, {@code manualIrrigationMm},
 * {@code MANUAL_IRRIGATION_MISSING}); I vira DH ({@code results.waterDeficitMm}). O DH não tem endpoint.
 *
 * <p><strong>Validates: Requirements 1.8, 1.9, 2.13, 2.14, 2.15</strong>
 */
@Tag("integration")
class ManualIrrigationContractBugConditionIntegrationTest extends PostgresIntegrationTest {

    private static final String ROUTE = "manual-irrigation";
    private static final String FIELD = "manualIrrigationMm";
    private static final LocalDate DAY_1 = LocalDate.of(2026, 4, 1);

    @Autowired
    MockMvc mvc;

    @Test
    void case1_newRouteAcceptsManualIrrigationUpsert() throws Exception {
        UUID areaId = create("/api/v1/areas", "{\"name\":\"Rota nova IM\"}");

        mvc.perform(post("/api/v1/areas/" + areaId + "/" + ROUTE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2026-04-01\",\"" + FIELD + "\":0}"))
                .andExpect(status().isOk());
    }

    @Test
    void case2_dayWithoutManualIrrigationReturnsManualIrrigationMissing() throws Exception {
        UUID areaId = setUp("Sem IM");
        LocalDate day3 = LocalDate.of(2026, 4, 3);
        mvc.perform(post("/api/v1/areas/" + areaId + "/daily-weather").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + day3 + "\",\"etpMm\":5,\"precipitationMm\":0}"))
                .andExpect(status().isOk());

        MvcResult result = mvc.perform(post("/api/v1/areas/" + areaId + "/water-balance/calculate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + day3 + "\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andReturn();

        String json = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<String> codes = JsonPath.read(json, "$.preconditions[*].code");
        assertThat(codes).containsExactly("MANUAL_IRRIGATION_MISSING");
        assertThat(json).contains("Não há Irrigação Manual da área na data 2026-04-03");
        assertThat(json).doesNotContain("Irrigação Real");
    }

    @Test
    void case3_balanceResponseExposesManualIrrigationAndWaterDeficit() throws Exception {
        UUID areaId = setUp("Resposta DH");
        mvc.perform(post("/api/v1/areas/" + areaId + "/daily-weather").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + DAY_1 + "\",\"etpMm\":8,\"precipitationMm\":0}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/areas/" + areaId + "/" + ROUTE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + DAY_1 + "\",\"" + FIELD + "\":0}"))
                .andExpect(status().isOk());

        MvcResult result = mvc.perform(post("/api/v1/areas/" + areaId + "/water-balance/calculate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + DAY_1 + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();

        String json = result.getResponse().getContentAsString();
        assertThat(has(json, "$.inputs.manualIrrigationMm")).as("inputs.manualIrrigationMm").isTrue();
        assertThat(has(json, "$.results.waterDeficitMm")).as("results.waterDeficitMm").isTrue();
        assertThat(has(json, "$.inputs.appliedIrrigationMm")).as("inputs.appliedIrrigationMm").isFalse();
        assertThat(has(json, "$.results.idealIrrigationMm")).as("results.idealIrrigationMm").isFalse();
    }

    @Test
    void case4_openApiHasNoOldTermsAndNoWaterDeficitEndpoint() throws Exception {
        String docs = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        for (String old : List.of("applied-irrigation", "appliedIrrigation", "AppliedIrrigation",
                "APPLIED_IRRIGATION", "idealIrrigation", "ideal_irrigation", "Irrigação real",
                "Irrigação Real", "Irrigação ideal")) {
            assertThat(docs).as("termo antigo no OpenAPI: %s", old).doesNotContain(old);
        }
        assertThat(docs).contains("/api/v1/areas/{areaId}/manual-irrigation", "manualIrrigationMm",
                "waterDeficitMm");
        assertThat(docs).doesNotContain("/water-deficit");
    }

    // ---------------------------------------------------------------- auxiliares

    private static boolean has(String json, String path) {
        try {
            return JsonPath.read(json, path) != null;
        } catch (com.jayway.jsonpath.PathNotFoundException e) {
            return false;
        }
    }

    /** Cadastro mínimo: solo, cultura, área e plano iniciando em 01/04/2026. */
    private UUID setUp(String name) throws Exception {
        UUID soilId = create("/api/v1/soil-profiles", "{\"soilType\":\"Solo " + name + "\","
                + "\"fieldCapacityGravimetricPct\":30,\"permanentWiltingPointGravimetricPct\":15,"
                + "\"bulkDensity\":1.2}");
        UUID cropId = create("/api/v1/crops", "{\"name\":\"Cultura " + name
                + "\",\"kc\":0.8,\"rootDepthMm\":400}");
        UUID areaId = create("/api/v1/areas", "{\"name\":\"" + name + "\"}");
        create("/api/v1/areas/" + areaId + "/management-plans", "{\"cropId\":\"" + cropId
                + "\",\"soilProfileId\":\"" + soilId + "\",\"startDate\":\"" + DAY_1
                + "\",\"fFactor\":0.50,\"sprinklerRateMmPerHour\":5,\"minIrrigationIntervalDays\":4,\"irrigationSystem\":\"SPRINKLER\",\"endDate\":\"2999-12-31\",\"active\":true}");
        return areaId;
    }

    private UUID create(String path, String body) throws Exception {
        MvcResult result = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
    }
}
