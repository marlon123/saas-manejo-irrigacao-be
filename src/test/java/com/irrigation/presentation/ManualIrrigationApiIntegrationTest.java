package com.irrigation.presentation;

import com.irrigation.support.PostgresIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * API da irrigação manual (IM) sobre o PostgreSQL real (tarefa 6.5, Fase 9): endpoint novo
 * {@code /manual-irrigation}, validações, período, área inexistente, exclusão de área com IM e a rota antiga
 * {@code /applied-irrigation} removida (404, nunca 405, sem gravar nada).
 *
 * <p>Absorve os casos da antiga verificação da 6.3 ({@code ManualIrrigationRemovedRouteVerificationIntegrationTest}).
 * A conferência do OpenAPI fica em {@code OpenApiTerminologyIntegrationTest}.
 *
 * <p><strong>Validates: Requirements 2.13, 2.14, 2.15, 3.4, 3.8, 3.10, 3.11</strong>
 */
@Tag("integration")
class ManualIrrigationApiIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    MockMvc mvc;

    // ---------------------------------------------------------------- POST: upsert

    @Test
    void postCreatesThenReplacesWithTheSameIdAndKeepsASingleRow() throws Exception {
        UUID areaId = createArea("Upsert IM");

        MvcResult created = upsert(areaId, "{\"date\":\"2026-04-10\",\"manualIrrigationMm\":12.5}")
                .andExpect(status().isOk()).andReturn();
        String createdJson = created.getResponse().getContentAsString();
        String id = JsonPath.read(createdJson, "$.id");
        assertThat((String) JsonPath.read(createdJson, "$.areaId")).isEqualTo(areaId.toString());
        assertThat((String) JsonPath.read(createdJson, "$.date")).isEqualTo("2026-04-10");
        assertThat(decimal(createdJson, "$.manualIrrigationMm")).isEqualByComparingTo("12.5");

        MvcResult replaced = upsert(areaId, "{\"date\":\"2026-04-10\",\"manualIrrigationMm\":0}")
                .andExpect(status().isOk()).andReturn();
        String replacedJson = replaced.getResponse().getContentAsString();
        assertThat((String) JsonPath.read(replacedJson, "$.id")).isEqualTo(id);
        assertThat(decimal(replacedJson, "$.manualIrrigationMm")).isEqualByComparingTo("0");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM manual_irrigation WHERE area_id = ?",
                Integer.class, areaId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT manual_irrigation_mm FROM manual_irrigation WHERE area_id = ?",
                BigDecimal.class, areaId)).isEqualByComparingTo("0");
    }

    // ---------------------------------------------------------------- GET por período

    @Test
    void getByPeriodReturnsTheInclusiveRangeInAscendingDateOrder() throws Exception {
        UUID areaId = createArea("Período IM");
        for (String date : List.of("2026-04-12", "2026-04-10", "2026-04-11", "2026-04-20", "2026-04-09")) {
            upsert(areaId, "{\"date\":\"" + date + "\",\"manualIrrigationMm\":5}").andExpect(status().isOk());
        }

        MvcResult result = mvc.perform(get(route(areaId)).param("from", "2026-04-10").param("to", "2026-04-12"))
                .andExpect(status().isOk()).andReturn();

        List<String> dates = JsonPath.read(result.getResponse().getContentAsString(), "$[*].date");
        assertThat(dates).containsExactly("2026-04-10", "2026-04-11", "2026-04-12");
    }

    // ---------------------------------------------------------------- 400 em manualIrrigationMm

    @Test
    void invalidManualIrrigationMmReturns400WithTheViolationOnThatField() throws Exception {
        UUID areaId = createArea("Validação mm");
        List<String> bodies = List.of(
                "{\"date\":\"2026-04-10\"}",
                "{\"date\":\"2026-04-10\",\"manualIrrigationMm\":-0.01}",
                "{\"date\":\"2026-04-10\",\"manualIrrigationMm\":1000.01}",
                "{\"date\":\"2026-04-10\",\"manualIrrigationMm\":1.234}");

        for (String body : bodies) {
            MvcResult result = upsert(areaId, body).andExpect(status().isBadRequest()).andReturn();
            List<String> fields = JsonPath.read(result.getResponse().getContentAsString(), "$.violations[*].field");
            assertThat(fields).as(body).containsExactly("manualIrrigationMm");
        }
        assertThat(count("manual_irrigation")).isZero();
    }

    @Test
    void theUpperLimitOf1000MmIsAcceptedAsABoundary() throws Exception {
        UUID areaId = createArea("Limite IM");

        upsert(areaId, "{\"date\":\"2026-04-10\",\"manualIrrigationMm\":1000}").andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- 400 em date

    @Test
    void missingOrFutureDateReturns400WithTheViolationOnDate() throws Exception {
        UUID areaId = createArea("Validação data");
        LocalDate tomorrow = LocalDate.now(ZoneOffset.UTC).plusDays(1);
        List<String> bodies = List.of(
                "{\"manualIrrigationMm\":5}",
                "{\"date\":\"" + tomorrow + "\",\"manualIrrigationMm\":5}");

        for (String body : bodies) {
            MvcResult result = upsert(areaId, body).andExpect(status().isBadRequest()).andReturn();
            List<String> fields = JsonPath.read(result.getResponse().getContentAsString(), "$.violations[*].field");
            assertThat(fields).as(body).containsExactly("date");
        }
        assertThat(count("manual_irrigation")).isZero();
    }

    // ---------------------------------------------------------------- 404 e período inválido

    @Test
    void unknownAreaReturns404ForPostAndGetAndPersistsNothing() throws Exception {
        UUID unknown = UUID.randomUUID();

        upsert(unknown, "{\"date\":\"2026-04-10\",\"manualIrrigationMm\":5}").andExpect(status().isNotFound());
        mvc.perform(get(route(unknown)).param("from", "2026-04-01").param("to", "2026-04-30"))
                .andExpect(status().isNotFound());

        assertThat(count("manual_irrigation")).isZero();
    }

    @Test
    void invalidPeriodReturns400() throws Exception {
        UUID areaId = createArea("Período inválido");

        MvcResult inverted = mvc.perform(get(route(areaId)).param("from", "2026-04-30").param("to", "2026-04-01"))
                .andExpect(status().isBadRequest()).andReturn();
        List<String> fields = JsonPath.read(inverted.getResponse().getContentAsString(), "$.violations[*].field");
        assertThat(fields).contains("from");

        // 2026-01-01 a 2027-01-02 são 367 dias (inclusivo); 2026-01-01 a 2027-01-01 são 366 e valem
        mvc.perform(get(route(areaId)).param("from", "2026-01-01").param("to", "2027-01-02"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(route(areaId)).param("from", "2026-01-01").param("to", "2027-01-01"))
                .andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- exclusão de área (DD-10)

    @Test
    void deletingAnAreaWithManualIrrigationReturns422NamingManualIrrigations() throws Exception {
        UUID areaId = createArea("Área com IM");
        upsert(areaId, "{\"date\":\"2026-04-10\",\"manualIrrigationMm\":5}").andExpect(status().isOk());

        MvcResult result = mvc.perform(delete("/api/v1/areas/" + areaId))
                .andExpect(status().isUnprocessableEntity()).andReturn();

        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("irrigações manuais");
        assertThat(count("areas")).isEqualTo(1);
        assertThat(count("manual_irrigation")).isEqualTo(1);
    }

    // ---------------------------------------------------------------- rota antiga removida (PA-13)

    @Test
    void oldRouteAnswers404ForGetAndPostAndWritesNothing() throws Exception {
        UUID areaId = createArea("Rota antiga");
        String old = "/api/v1/areas/" + areaId + "/applied-irrigation";

        MvcResult getResult = mvc.perform(get(old).param("from", "2026-04-01").param("to", "2026-04-30"))
                .andReturn();
        MvcResult postResult = mvc.perform(post(old).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2026-04-01\",\"appliedIrrigationMm\":5}"))
                .andReturn();

        assertThat(getResult.getResponse().getStatus()).as("GET rota antiga").isEqualTo(404);
        assertThat(postResult.getResponse().getStatus()).as("POST rota antiga").isEqualTo(404);
        assertThat(count("manual_irrigation")).isZero();
    }

    // ---------------------------------------------------------------- auxiliares

    private static String route(UUID areaId) {
        return "/api/v1/areas/" + areaId + "/manual-irrigation";
    }

    private org.springframework.test.web.servlet.ResultActions upsert(UUID areaId, String body) throws Exception {
        return mvc.perform(post(route(areaId)).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private UUID createArea(String name) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/areas").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private static BigDecimal decimal(String json, String path) {
        Object value = JsonPath.read(json, path);
        return new BigDecimal(value.toString());
    }
}
