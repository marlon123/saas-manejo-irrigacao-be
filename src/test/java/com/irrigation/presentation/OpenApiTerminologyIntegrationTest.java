package com.irrigation.presentation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.irrigation.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Terminologia do OpenAPI após a renomeação IR para IM e I para DH (tarefa 6.5, Fase 9). Confere o JSON inteiro
 * de {@code /v3/api-docs} (caminhos, esquemas, descrições, exemplos e tags). O corpo é lido em UTF-8, porque o
 * MockMvc decodifica em ISO-8859-1 por padrão. {@code irrigationRecommended} continua permitido.
 *
 * <p><strong>Validates: Requirements 2.13, 2.14, 2.15, 3.10</strong>
 */
@Tag("integration")
class OpenApiTerminologyIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    MockMvc mvc;

    private String apiDocs() throws Exception {
        return mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void apiDocsHaveNoOldTermAnywhere() throws Exception {
        String docs = apiDocs();

        for (String old : List.of("applied-irrigation", "appliedIrrigation", "AppliedIrrigation",
                "APPLIED_IRRIGATION", "idealIrrigation", "ideal_irrigation", "Irrigação real", "Irrigação Real",
                "irrigação real", "Irrigação ideal", "irrigação ideal")) {
            assertThat(docs).as("termo antigo no OpenAPI: %s", old).doesNotContain(old);
        }
    }

    @Test
    void apiDocsHaveTheNewTermsAndNoWaterDeficitEndpoint() throws Exception {
        String docs = apiDocs();

        assertThat(docs).contains("/api/v1/areas/{areaId}/manual-irrigation", "manualIrrigationMm",
                "waterDeficitMm", "Irrigação manual");
        // o enum de códigos de pré-condição, se estiver no esquema, traz o código novo
        if (docs.contains("WEATHER_MISSING")) {
            assertThat(docs).contains("MANUAL_IRRIGATION_MISSING");
        }
        // o DH é calculado e devolvido no resultado; não tem endpoint próprio
        assertThat(docs).doesNotContain("/water-deficit");
    }

    /**
     * Documentação do sistema de irrigação do plano e do tempo de volta do pivô (tarefa 5.5).
     *
     * <p><strong>Validates: Requirements 7.6, 7.7, 7.8, 9.6, 9.14, 10.9, 11.3, 12.11</strong>
     */
    @Test
    void apiDocsDescribeTheIrrigationSystemAndThePivotTiming() throws Exception {
        JsonNode schemas = new ObjectMapper().readTree(apiDocs()).at("/components/schemas");

        // Tipo legado da área: obsoleto na requisição e na resposta.
        for (String schema : List.of("AreaRequest", "AreaResponse")) {
            JsonNode legacy = schemas.at("/" + schema + "/properties/irrigationSystemType");
            assertThat(legacy.at("/deprecated").asBoolean()).as("deprecated em %s", schema).isTrue();
        }

        // Sistema do plano: obrigatório na requisição; descrição e os dois valores nos dois esquemas.
        JsonNode planRequest = schemas.at("/ManagementPlanRequest");
        assertThat(textsOf(planRequest.at("/required"))).contains("irrigationSystem", "endDate", "active");
        for (String schema : List.of("ManagementPlanRequest", "ManagementPlanResponse")) {
            JsonNode system = schemas.at("/" + schema + "/properties/irrigationSystem");
            assertThat(system.at("/description").asText()).as("descrição em %s", schema)
                    .contains("DH ÷ taxa do aspersor").contains("pivô central");
            assertThat(textsOf(system.at("/enum"))).as("valores em %s, sem repetição", schema)
                    .containsExactlyInAnyOrder("SPRINKLER", "CENTER_PIVOT");
        }

        // Tempo de volta do pivô: descrição, os dois status e o texto de nova irrigação.
        // O springdoc (OpenAPI 3.0) descarta a descrição da propriedade que é só um $ref; vale a do esquema.
        JsonNode pivotTiming = schemas.at("/ResultsResponse/properties/pivotTiming");
        assertThat(pivotTiming.at("/allOf/0/$ref").asText()).endsWith("/PivotTimingResponse");
        assertThat(pivotTiming.at("/nullable").asBoolean()).as("nulidade documentada").isTrue();
        assertThat(pivotTiming.at("/description").asText()).contains("Tempo de volta do pivô central")
                .contains("Nulo quando o dia não é recomendado").contains("aspersor").contains("4.0");
        assertThat(schemas.at("/PivotTimingResponse/description").asText()).contains("Tempo de volta do pivô central");
        JsonNode status = schemas.at("/PivotTimingResponse/properties/status");
        assertThat(textsOf(status.at("/enum"))).containsExactlyInAnyOrder("CONFIGURATION_FOUND",
                "REIRRIGATION_REQUIRED");
        assertThat(status.at("/description").asText()).contains("CONFIGURATION_FOUND")
                .contains("REIRRIGATION_REQUIRED").contains("22,0 mm").contains("irrigar novamente");

        // Instantâneo do sistema do plano nas entradas do balanço: nulo em balanços anteriores.
        JsonNode inputsSystem = schemas.at("/InputsResponse/properties/irrigationSystem");
        assertThat(inputsSystem.at("/nullable").asBoolean()).isTrue();
        assertThat(inputsSystem.at("/description").asText()).contains("instantâneo").contains("nulo em balanços")
                .contains("4.0");
        assertThat(textsOf(inputsSystem.at("/enum"))).containsExactlyInAnyOrder("SPRINKLER", "CENTER_PIVOT");
    }

    private static List<String> textsOf(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }
}
