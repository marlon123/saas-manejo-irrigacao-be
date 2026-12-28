package com.irrigation.presentation.security;

import com.irrigation.support.SecurityIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Rotas públicas, 401 e 403, CSRF por cabeçalho e CORS (Req 3.1, 4, 5.2, 5.3, 5.5). */
class AuthorizationAndCsrfIntegrationTest extends SecurityIntegrationTest {

    private static final String AREA_BODY = "{\"name\":\"Talhão\",\"areaHectares\":10.5}";

    @Test
    void publicRoutesAnswerWithoutLogin() throws Exception {
        anon.perform(get("/api/v1/health")).andExpect(status().isOk());
        anon.perform(get("/api/v1/auth/csrf")).andExpect(status().isOk())
                .andExpect(jsonPath("$.headerName").value("X-CSRF-TOKEN"))
                .andExpect(jsonPath("$.token").isNotEmpty());
        anon.perform(get("/actuator/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void openApiIsPublicWhenEnabledAsInTheDevProfile() throws Exception {
        anon.perform(get("/v3/api-docs")).andExpect(status().isOk());
    }

    @Test
    void anonymousHealthShowsNoComponentsButTheAdminSeesThem() throws Exception {
        approvedAdmin("agrofluxo_adm", "admin@example.com", PASSWORD);
        Browser admin = loginAs("agrofluxo_adm", PASSWORD);

        anon.perform(get("/actuator/health")).andExpect(jsonPath("$.components").doesNotExist());
        anon.perform(get("/actuator/health").session(admin.session))
                .andExpect(jsonPath("$.components.db.status").value("UP"));
    }

    @Test
    void businessApisRequireAuthenticationWith401InTheProblemEnvelope() throws Exception {
        for (String path : new String[] {"/api/v1/areas", "/api/v1/crops", "/api/v1/soil-profiles",
                "/api/v1/recommendations"}) {
            anon.perform(get(path))
                    .andExpect(status().isUnauthorized())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.title").value("Não autenticado"))
                    .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                    .andExpect(jsonPath("$.stackTrace").doesNotExist())
                    .andExpect(header().doesNotExist("WWW-Authenticate"));
        }
    }

    @Test
    void anythingNotExplicitlyAllowedIsDenied() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);
        Browser user = loginAs("fulano.tal", PASSWORD);

        anon.perform(get("/actuator/info")).andExpect(status().isUnauthorized());
        anon.perform(get("/qualquer/coisa")).andExpect(status().isUnauthorized());
        anon.perform(get("/qualquer/coisa").session(user.session)).andExpect(status().isForbidden());
        anon.perform(get("/actuator/info").session(user.session)).andExpect(status().isForbidden());
    }

    @Test
    void commonUserGets403OnAdminRoutesAndAdminPassesAuthorization() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);
        approvedAdmin("agrofluxo_adm", "admin@example.com", PASSWORD);
        Browser user = loginAs("fulano.tal", PASSWORD);
        Browser admin = loginAs("agrofluxo_adm", PASSWORD);

        anon.perform(get("/api/v1/admin/access-requests").session(user.session))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Acesso negado"))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        // o administrador passa pela autorização (a rota só existe na Tarefa 4, então aqui não é 401 nem 403)
        int adminStatus = anon.perform(get("/api/v1/admin/access-requests").session(admin.session))
                .andReturn().getResponse().getStatus();
        assertThat(adminStatus).isNotIn(401, 403);
    }

    @Test
    void stateChangingRequestWithoutCsrfTokenIs403() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);
        Browser user = loginAs("fulano.tal", PASSWORD);

        anon.perform(post("/api/v1/areas").session(user.session)
                        .contentType(MediaType.APPLICATION_JSON).content(AREA_BODY))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Token CSRF ausente ou inválido."))
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }

    @Test
    void invalidCsrfTokenIs403AndTheValidOneIsAccepted() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);
        Browser user = loginAs("fulano.tal", PASSWORD);

        anon.perform(post("/api/v1/areas").session(user.session).header("X-CSRF-TOKEN", "token-invalido")
                        .contentType(MediaType.APPLICATION_JSON).content(AREA_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        anon.perform(post("/api/v1/areas").session(user.session).header("X-CSRF-TOKEN", user.csrfToken)
                        .contentType(MediaType.APPLICATION_JSON).content(AREA_BODY))
                .andExpect(status().isCreated());
    }

    @Test
    void loginRotatesTheCsrfTokenSoTheAnonymousOneStopsWorking() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);
        Browser browser = visitor();
        String anonymousToken = browser.csrfToken;
        assertThat(attemptLogin(browser, "fulano.tal", PASSWORD).getResponse().getStatus()).isEqualTo(200);

        // mesma sessão do navegador, já autenticada, mas com o token de antes do login
        anon.perform(post("/api/v1/areas").session(browser.session).header("X-CSRF-TOKEN", anonymousToken)
                        .contentType(MediaType.APPLICATION_JSON).content(AREA_BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    void csrfTokenEndpointIsStablePerSession() throws Exception {
        Browser browser = visitor();

        anon.perform(get("/api/v1/auth/csrf").session(browser.session))
                .andExpect(jsonPath("$.token").value(browser.csrfToken));
    }

    @Test
    void preflightFromAnAllowedOriginIsAnsweredWithCredentialsAndTheCsrfHeader() throws Exception {
        anon.perform(options("/api/v1/areas")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type,x-csrf-token"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"))
                .andExpect(header().string("Access-Control-Allow-Headers",
                        org.hamcrest.Matchers.containsStringIgnoringCase("X-CSRF-TOKEN")));
    }

    @Test
    void originNotListedIsRefusedAndNeverGetsTheCorsHeaders() throws Exception {
        anon.perform(options("/api/v1/areas")
                        .header("Origin", "https://site-malicioso.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
        anon.perform(get("/api/v1/auth/csrf").header("Origin", "https://site-malicioso.example"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void allowedOriginGetsCorsHeadersOnNormalRequests() throws Exception {
        anon.perform(get("/api/v1/auth/csrf").header("Origin", "http://localhost:5173"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }

    @Test
    void securityHeadersAreSentOnAuthenticatedResponses() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);
        Browser user = loginAs("fulano.tal", PASSWORD);

        anon.perform(get("/api/v1/areas").session(user.session))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
    }
}
