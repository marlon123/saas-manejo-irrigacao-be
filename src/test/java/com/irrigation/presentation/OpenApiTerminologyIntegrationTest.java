package com.irrigation.presentation;

import com.irrigation.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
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
}
