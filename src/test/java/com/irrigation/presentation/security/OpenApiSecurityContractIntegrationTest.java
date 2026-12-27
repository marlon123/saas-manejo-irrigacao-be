package com.irrigation.presentation.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.irrigation.support.SecurityIntegrationTest;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** O contrato OpenAPI descreve a sessão, o CSRF e as respostas 401, 403 e 429 (Req 4.3 da spec, tarefa 4.3). */
class OpenApiSecurityContractIntegrationTest extends SecurityIntegrationTest {

    /**
     * Login, logout e solicitação de acesso não usam a sessão, mas exigem o token CSRF. A exigência precisa estar na
     * operação para o Swagger UI enviar o cabeçalho que o usuário informou em Authorize.
     */
    private static boolean onlyCsrf(JsonNode operation) {
        JsonNode security = operation.get("security");
        return security != null && security.size() == 1 && security.get(0).has("csrfHeader")
                && !security.get(0).has("sessionCookie");
    }

    private JsonNode docs() throws Exception {
        return objectMapper.readTree(anon.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString());
    }

    @Test
    void securitySchemesDescribeTheSessionCookieAndTheCsrfHeader() throws Exception {
        JsonNode schemes = docs().get("components").get("securitySchemes");

        assertThat(schemes.get("sessionCookie").get("in").asText()).isEqualTo("cookie");
        assertThat(schemes.get("sessionCookie").get("name").asText()).isEqualTo("AGROFLUXO_SESSION");
        assertThat(schemes.get("csrfHeader").get("in").asText()).isEqualTo("header");
        assertThat(schemes.get("csrfHeader").get("name").asText()).isEqualTo("X-CSRF-TOKEN");
    }

    @Test
    void protectedOperationsDocument401And403() throws Exception {
        JsonNode paths = docs().get("paths");

        for (String path : new String[] {"/api/v1/areas", "/api/v1/admin/access-requests",
                "/api/v1/admin/access-requests/{id}/approve", "/api/v1/auth/me"}) {
            paths.get(path).fields().forEachRemaining(method -> {
                JsonNode responses = method.getValue().get("responses");
                assertThat(responses.has("401")).as(path + " " + method.getKey() + " 401").isTrue();
                assertThat(responses.has("403")).as(path + " " + method.getKey() + " 403").isTrue();
            });
        }
    }

    @Test
    void accessRequestEndpointsAreDocumentedWithTheirResponses() throws Exception {
        JsonNode paths = docs().get("paths");

        JsonNode request = paths.get("/api/v1/auth/access-requests").get("post");
        assertThat(onlyCsrf(request)).isTrue();
        assertThat(request.get("responses").fieldNames()).toIterable().contains("202", "400", "403");

        JsonNode login = paths.get("/api/v1/auth/login").get("post");
        assertThat(onlyCsrf(login)).isTrue();
        assertThat(login.get("responses").fieldNames()).toIterable().contains("200", "400", "401", "403", "429");

        assertThat(paths.get("/api/v1/auth/csrf").get("get").get("security").isEmpty()).isTrue();
        assertThat(onlyCsrf(paths.get("/api/v1/auth/logout").get("post"))).isTrue();
        assertThat(paths.get("/api/v1/admin/access-requests/{id}/reject").get("post").get("responses").fieldNames())
                .toIterable().contains("200", "404", "422");
    }
}
