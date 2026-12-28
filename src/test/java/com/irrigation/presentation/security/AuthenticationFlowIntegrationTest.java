package com.irrigation.presentation.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.irrigation.support.SecurityIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Login, sessão atual, logout e expiração (Req 1, 5.1, 5.2, 2.7). */
class AuthenticationFlowIntegrationTest extends SecurityIntegrationTest {

    @Test
    void validLoginByUsernameReturnsUserRolesAndNewCsrfToken() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);
        Browser browser = visitor();
        String oldSessionId = browser.session.getId();
        String oldToken = browser.csrfToken;

        MvcResult result = attemptLogin(browser, "fulano.tal", PASSWORD);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode body = json(result);
        assertThat(body.get("username").asText()).isEqualTo("fulano.tal");
        assertThat(body.get("fullName").asText()).isEqualTo("Fulano de Tal");
        assertThat(body.get("email").asText()).isEqualTo("fulano@example.com");
        assertThat(body.get("roles")).extracting(JsonNode::asText).containsExactly("USER");
        assertThat(body.get("csrf").get("headerName").asText()).isEqualTo("X-CSRF-TOKEN");
        assertThat(body.get("csrf").get("token").asText()).isNotBlank().isNotEqualTo(oldToken);
        // identificador da sessão renovado (proteção contra fixação de sessão)
        MockHttpSession after = (MockHttpSession) result.getRequest().getSession(false);
        assertThat(after.getId()).isNotEqualTo(oldSessionId);
        // nada de senha nem hash na resposta
        assertThat(result.getResponse().getContentAsString()).doesNotContain(PASSWORD).doesNotContain("{bcrypt}")
                .doesNotContain("password");
    }

    @Test
    void identifierIsCaseInsensitiveIgnoresEdgeSpacesAndAcceptsEmail() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);

        for (String identifier : List.of("  FULANO.Tal ", "Fulano@Example.COM", " fulano@example.com  ")) {
            assertThat(attemptLogin(visitor(), identifier, PASSWORD).getResponse().getStatus())
                    .as(identifier).isEqualTo(200);
        }
    }

    @Test
    void adminLoginShowsBothRoles() throws Exception {
        approvedAdmin("agrofluxo_adm", "admin@example.com", PASSWORD);

        MvcResult result = attemptLogin(visitor(), "agrofluxo_adm", PASSWORD);

        assertThat(json(result).get("roles")).extracting(JsonNode::asText).containsExactly("ADMIN", "USER");
    }

    @Test
    void everyFailureLooksTheSameAndIsA401WithAGenericMessage() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);
        pendingUser("pendente.um", "pendente@example.com", PASSWORD);
        rejectedUser("rejeitado.um", "rejeitado@example.com");

        List<String> bodies = new java.util.ArrayList<>();
        for (String[] attempt : new String[][] {
                {"fulano.tal", "senha-errada-999"},
                {"inexistente.x", PASSWORD},
                {"pendente.um", PASSWORD},
                {"pendente@example.com", PASSWORD},
                {"rejeitado.um", PASSWORD},
                {"rejeitado@example.com", PASSWORD}}) {
            MvcResult result = attemptLogin(visitor(), attempt[0], attempt[1]);
            assertThat(result.getResponse().getStatus()).as(attempt[0]).isEqualTo(401);
            assertThat(result.getResponse().getContentType()).startsWith("application/problem+json");
            assertThat(result.getResponse().getHeader("WWW-Authenticate")).isNull();
            assertThat(result.getRequest().getSession(false).getAttribute("SPRING_SECURITY_CONTEXT")).isNull();
            bodies.add(result.getResponse().getContentAsString());
        }
        assertThat(bodies).hasSize(6).containsOnly(bodies.get(0));
        assertThat(bodies.get(0)).doesNotContain("fulano").doesNotContain("pendente").doesNotContain("senha");
        // código estável: o frontend distingue login recusado de sessão ausente sem ler o texto
        assertThat((String) com.jayway.jsonpath.JsonPath.read(bodies.get(0), "$.code")).isEqualTo("INVALID_CREDENTIALS");
    }

    @Test
    void malformedLoginBodyIs400WithViolations() throws Exception {
        Browser browser = visitor();

        anon.perform(post("/api/v1/auth/login").session(browser.session)
                        .header("X-CSRF-TOKEN", browser.csrfToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"identifier\":\"\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations").isArray());
    }

    @Test
    void sessionQueryReturnsTheUserOrA401() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);

        anon.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(header().doesNotExist("WWW-Authenticate"));

        Browser browser = loginAs("fulano.tal", PASSWORD);
        anon.perform(get("/api/v1/auth/me").session(browser.session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("fulano.tal"))
                .andExpect(jsonPath("$.roles[0]").value("USER"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
    }

    @Test
    void logoutEndsTheSessionAndExpiresTheCookie() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);
        Browser browser = loginAs("fulano.tal", PASSWORD);

        MvcResult result = anon.perform(post("/api/v1/auth/logout").session(browser.session)
                        .header("X-CSRF-TOKEN", browser.csrfToken))
                .andExpect(status().isNoContent())
                .andReturn();

        String cookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(cookie).startsWith("AGROFLUXO_SESSION=;").contains("Max-Age=0").contains("HttpOnly");
        assertThat(browser.session.isInvalid()).isTrue();
    }

    @Test
    void logoutWithoutAnAuthenticatedSessionIsAlsoA204ButNeedsCsrf() throws Exception {
        Browser visitor = visitor();

        anon.perform(post("/api/v1/auth/logout").session(visitor.session).header("X-CSRF-TOKEN", visitor.csrfToken))
                .andExpect(status().isNoContent());
        anon.perform(post("/api/v1/auth/logout"))
                .andExpect(status().isForbidden());
    }

    @Test
    void expiredOrInvalidatedSessionGets401WithoutRedirect() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);
        Browser browser = loginAs("fulano.tal", PASSWORD);
        anon.perform(get("/api/v1/auth/me").session(browser.session)).andExpect(status().isOk());

        browser.session.invalidate();

        anon.perform(get("/api/v1/auth/me").session(browser.session))
                .andExpect(status().isUnauthorized());
        anon.perform(get("/api/v1/areas").session(browser.session))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    void pendingAccountCannotBeAuthenticatedEvenWithTheRightPassword() throws Exception {
        pendingUser("pendente.um", "pendente@example.com", PASSWORD);

        assertThat(attemptLogin(visitor(), "pendente.um", PASSWORD).getResponse().getStatus()).isEqualTo(401);
        anon.perform(get("/api/v1/areas")).andExpect(status().isUnauthorized());
    }
}
