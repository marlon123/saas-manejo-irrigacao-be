package com.irrigation.infrastructure.config;

import com.irrigation.presentation.dto.DailyWaterBalanceResponse;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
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

    static final String SESSION_COOKIE = "sessionCookie";
    static final String CSRF_HEADER = "csrfHeader";

    /**
     * Toda operação protegida (sem {@code @SecurityRequirements} vazio) ganha as respostas 401 e 403 do envelope
     * Problem Details, para o contrato refletir a autenticação por sessão e o CSRF.
     */
    @Bean
    public OpenApiCustomizer securityResponsesCustomizer() {
        return openApi -> {
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().values().forEach(path -> path.readOperations().forEach(operation -> {
                // Sem exigência própria vale a global (sessão + CSRF). Operações públicas só com CSRF, ou sem nada, não usam a sessão.
                boolean usesSession = operation.getSecurity() == null
                        || operation.getSecurity().stream().anyMatch(r -> r.containsKey(SESSION_COOKIE));
                if (!usesSession || operation.getResponses() == null) {
                    return;
                }
                operation.getResponses().putIfAbsent("401",
                        new ApiResponse().description("Sem sessão válida ou sessão expirada"));
                operation.getResponses().putIfAbsent("403",
                        new ApiResponse().description("Papel insuficiente ou token CSRF ausente/inválido"));
            }));
        };
    }

    @Bean
    public OpenAPI irrigationOpenApi() {
        return new OpenAPI()
                .components(new Components()
                        .addSecuritySchemes(SESSION_COOKIE, new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.COOKIE)
                                .name("AGROFLUXO_SESSION")
                                .description("Cookie de sessão HttpOnly criado por POST /api/v1/auth/login. "
                                        + "O navegador o envia sozinho (use credentials: include)."))
                        .addSecuritySchemes(CSRF_HEADER, new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.HEADER)
                                .name("X-CSRF-TOKEN")
                                .description("Token CSRF de GET /api/v1/auth/csrf ou da resposta do login. "
                                        + "Obrigatório em POST, PUT, PATCH e DELETE.")))
                .addSecurityItem(new SecurityRequirement().addList(SESSION_COOKIE).addList(CSRF_HEADER))
                .info(new Info()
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
