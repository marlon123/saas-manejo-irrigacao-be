package com.irrigation.infrastructure.config;

import com.irrigation.presentation.dto.DailyWaterBalanceResponse;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.ComposedSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.info.Info;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Metadados da documentação OpenAPI (Req 12). A especificação é servida em
 * {@code GET /v3/api-docs} e a interface interativa em {@code /swagger-ui.html}.
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI irrigationOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Irrigation Management API")
                .version("v1")
                .description("API de manejo de irrigação agrícola: áreas, culturas, perfis de solo "
                        + "e histórico de recomendações de irrigação."));
    }

    /**
     * No OpenAPI 3.0 uma propriedade que é só um {@code $ref} perde a descrição e a nulidade. Para as
     * propriedades de objeto aninhado e opcionais, envolve o {@code $ref} em {@code allOf} e mantém a
     * descrição e {@code nullable} de {@code @Schema} (o modelo do Springdoc já os descartou no $ref). O JSON de resposta não muda.
     */
    @Bean
    public OpenApiCustomizer nullableReferenceCustomizer() {
        return openApi -> {
            if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
                return;
            }
            Schema<?> results = openApi.getComponents().getSchemas().get("ResultsResponse");
            if (results == null || results.getProperties() == null) {
                return;
            }
            Schema<?> pivotTiming = (Schema<?>) results.getProperties().get("pivotTiming");
            if (pivotTiming != null && pivotTiming.get$ref() != null) {
                Schema<?> reference = new Schema<>().$ref(pivotTiming.get$ref());
                ComposedSchema wrapped = new ComposedSchema();
                wrapped.addAllOfItem(reference);
                wrapped.setDescription(DailyWaterBalanceResponse.PIVOT_TIMING_DESCRIPTION);
                wrapped.setNullable(true);
                results.getProperties().put("pivotTiming", wrapped);
            }
        };
    }}
