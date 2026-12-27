package com.irrigation.presentation.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.irrigation.support.SecurityIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Solicitação pública de acesso e administração das solicitações pela API HTTP (Req 2, 5.2, 5.3). */
class AccessRequestApiIntegrationTest extends SecurityIntegrationTest {

    private static final String REQUEST_PASSWORD = "senha-do-solicitante-1";

    private String body(String name, String email) throws Exception {
        return objectMapper.writeValueAsString(Map.of("fullName", name, "email", email, "gender", "Masculino",
                "phone", "(11) 91234-5678", "password", REQUEST_PASSWORD));
    }

    private MvcResult submit(Browser visitor, String json) throws Exception {
        return anon.perform(post("/api/v1/auth/access-requests").session(visitor.session)
                .header("X-CSRF-TOKEN", visitor.csrfToken).contentType(MediaType.APPLICATION_JSON).content(json))
                .andReturn();
    }

    private Browser admin() throws Exception {
        approvedAdmin("agrofluxo_adm", "admin@example.com", PASSWORD);
        return loginAs("agrofluxo_adm", PASSWORD);
    }

    private JsonNode list(Browser admin, String query) throws Exception {
        MvcResult result = anon.perform(get("/api/v1/admin/access-requests" + query).session(admin.session))
                .andExpect(status().isOk()).andReturn();
        return json(result);
    }

    private String decide(Browser admin, String id, String action, String json) throws Exception {
        var request = post("/api/v1/admin/access-requests/" + id + "/" + action).session(admin.session)
                .header("X-CSRF-TOKEN", admin.csrfToken);
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return anon.perform(request).andReturn().getResponse().getContentAsString();
    }

    private String pendingId(Browser admin, String email) throws Exception {
        for (JsonNode item : list(admin, "?status=PENDING&size=100").get("content")) {
            if (item.get("email").asText().equals(email)) {
                return item.get("id").asText();
            }
        }
        throw new AssertionError("solicitação não encontrada: " + email);
    }

    @Test
    void validRequestIs202WithoutBodyAndSavesAPendingAccountWithAHashedPassword() throws Exception {
        MvcResult result = submit(visitor(), body("Luiz Paulo da Silva Campos", " Luiz@Example.com "));

        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        assertThat(result.getResponse().getContentAsString()).isEmpty();
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM accounts");
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(row.get("username")).isEqualTo("luiz.campos");
        assertThat(row.get("email")).isEqualTo("luiz@example.com");
        assertThat(row.get("phone")).isEqualTo("11912345678");
        assertThat(row.get("gender")).isEqualTo("MALE");
        assertThat((String) row.get("password_hash")).startsWith("{bcrypt}").doesNotContain(REQUEST_PASSWORD);
        assertThat(jdbc.queryForList("SELECT role FROM account_roles", String.class)).containsExactly("USER");
    }

    @Test
    void requestDoesNotCreateAnAuthenticatedSessionNorLetThePersonIn() throws Exception {
        Browser visitor = visitor();
        submit(visitor, body("Luiz Campos", "luiz@example.com"));

        anon.perform(get("/api/v1/auth/me").session(visitor.session)).andExpect(status().isUnauthorized());
        anon.perform(get("/api/v1/areas").session(visitor.session)).andExpect(status().isUnauthorized());
        assertThat(attemptLogin(visitor(), "luiz@example.com", REQUEST_PASSWORD).getResponse().getStatus())
                .isEqualTo(401);
        assertThat(attemptLogin(visitor(), "luiz.campos", REQUEST_PASSWORD).getResponse().getStatus())
                .isEqualTo(401);
    }

    @Test
    void newAndAlreadyRegisteredEmailGetTheSameResponseAndNoDuplicateIsCreated() throws Exception {
        MvcResult first = submit(visitor(), body("Luiz Campos", "luiz@example.com"));
        MvcResult second = submit(visitor(), body("Outro Nome", "LUIZ@example.com"));

        assertThat(second.getResponse().getStatus()).isEqualTo(first.getResponse().getStatus()).isEqualTo(202);
        assertThat(second.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounts", Integer.class)).isEqualTo(1);
    }

    @Test
    void sameNameGetsTheNextFreeSuffixAndRejectedNamesAreNeverReused() throws Exception {
        Browser admin = admin();
        submit(visitor(), body("Luiz Campos", "a@example.com"));
        decide(admin, pendingId(admin, "a@example.com"), "reject", null);

        submit(visitor(), body("Luiz Paulo Campos", "b@example.com"));
        submit(visitor(), body("Luiz Campos", "c@example.com"));

        assertThat(jdbc.queryForList("SELECT username FROM accounts WHERE email IN ('b@example.com','c@example.com') "
                + "ORDER BY username", String.class)).containsExactly("luiz.campos2", "luiz.campos3");
    }

    @Test
    void invalidDataIs400WithOneViolationPerField() throws Exception {
        Browser visitor = visitor();
        String invalid = objectMapper.writeValueAsString(Map.of("fullName", "Luiz", "email", "x", "gender", "Outro",
                "phone", "12", "password", "curta"));

        anon.perform(post("/api/v1/auth/access-requests").session(visitor.session)
                        .header("X-CSRF-TOKEN", visitor.csrfToken).contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.violations[*].field").value(
                        org.hamcrest.Matchers.containsInAnyOrder("fullName", "email", "gender", "phone", "password")))
                .andExpect(jsonPath("$.violations[?(@.field=='password')].message").value(
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(org.hamcrest.Matchers.containsString("curta")))));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounts", Integer.class)).isZero();
    }

    @Test
    void passwordLimitIsMeasuredInUtf8Bytes() throws Exception {
        // 37 caracteres de 2 bytes = 74 bytes (acima de 72); 36 = 72 (válida)
        Browser visitor = visitor();
        String tooLong = objectMapper.writeValueAsString(Map.of("fullName", "Luiz Campos", "email", "a@example.com",
                "gender", "Masculino", "phone", "11912345678", "password", "é".repeat(37)));
        String ok = objectMapper.writeValueAsString(Map.of("fullName", "Luiz Campos", "email", "b@example.com",
                "gender", "Masculino", "phone", "11912345678", "password", "é".repeat(36)));

        assertThat(submit(visitor, tooLong).getResponse().getStatus()).isEqualTo(400);
        assertThat(submit(visitor, ok).getResponse().getStatus()).isEqualTo(202);
    }

    @Test
    void requestWithoutCsrfTokenIs403() throws Exception {
        anon.perform(post("/api/v1/auth/access-requests").contentType(MediaType.APPLICATION_JSON)
                        .content(body("Luiz Campos", "luiz@example.com")))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounts", Integer.class)).isZero();
    }

    @Test
    void adminListsRequestsByStatusWithPaginationAndWithoutHashes() throws Exception {
        Browser admin = admin();
        for (int i = 0; i < 3; i++) {
            submit(visitor(), body("Pessoa Numero" + i, "pessoa" + i + "@example.com"));
        }

        JsonNode pending = list(admin, "?status=PENDING&page=0&size=2");

        assertThat(pending.get("totalElements").asInt()).isEqualTo(3);
        assertThat(pending.get("totalPages").asInt()).isEqualTo(2);
        assertThat(pending.get("content")).hasSize(2);
        JsonNode first = pending.get("content").get(0);
        assertThat(first.get("status").asText()).isEqualTo("PENDING");
        assertThat(first.get("gender").asText()).isEqualTo("Masculino");
        assertThat(first.get("phone").asText()).isEqualTo("11912345678");
        assertThat(first.get("createdAt").asText()).isNotBlank();
        assertThat(first.get("username").asText()).isNotBlank();
        assertThat(pending.toString()).doesNotContain("password").doesNotContain("{bcrypt}")
                .doesNotContain(REQUEST_PASSWORD);
        assertThat(list(admin, "?status=PENDING&page=1&size=2").get("content")).hasSize(1);
        assertThat(list(admin, "?status=REJECTED").get("totalElements").asInt()).isZero();
        // sem filtro: as 3 pendentes e o próprio administrador
        assertThat(list(admin, "").get("totalElements").asInt()).isEqualTo(4);
    }

    @Test
    void invalidStatusOrPageIs400() throws Exception {
        Browser admin = admin();

        anon.perform(get("/api/v1/admin/access-requests?status=OUTRO").session(admin.session))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.violations[0].field").value("status"));
        anon.perform(get("/api/v1/admin/access-requests?page=-1").session(admin.session))
                .andExpect(status().isBadRequest());
        anon.perform(get("/api/v1/admin/access-requests?size=0").session(admin.session))
                .andExpect(status().isBadRequest());
    }

    @Test
    void approvedPersonCanLogInWithEmailAndPassword() throws Exception {
        Browser admin = admin();
        submit(visitor(), body("Luiz Paulo da Silva Campos", "luiz@example.com"));
        String id = pendingId(admin, "luiz@example.com");

        JsonNode approved = objectMapper.readTree(decide(admin, id, "approve", null));

        assertThat(approved.get("status").asText()).isEqualTo("APPROVED");
        assertThat(approved.get("decidedAt").asText()).isNotBlank();
        MvcResult login = attemptLogin(visitor(), "luiz@example.com", REQUEST_PASSWORD);
        assertThat(login.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(login).get("username").asText()).isEqualTo("luiz.campos");
        assertThat(json(login).get("roles")).extracting(JsonNode::asText).containsExactly("USER");
    }

    @Test
    void rejectedPersonCannotLogInTheHashIsDiscardedAndTheEmailIsFreed() throws Exception {
        Browser admin = admin();
        submit(visitor(), body("Luiz Campos", "luiz@example.com"));
        String id = pendingId(admin, "luiz@example.com");

        JsonNode rejected = objectMapper.readTree(decide(admin, id, "reject", "{\"reason\":\"dados incompletos\"}"));

        assertThat(rejected.get("status").asText()).isEqualTo("REJECTED");
        assertThat(rejected.get("rejectionReason").asText()).isEqualTo("dados incompletos");
        assertThat(jdbc.queryForObject("SELECT password_hash FROM accounts WHERE id = ?::uuid", String.class, id)).isNull();
        assertThat(attemptLogin(visitor(), "luiz@example.com", REQUEST_PASSWORD).getResponse().getStatus())
                .isEqualTo(401);
        assertThat(submit(visitor(), body("Luiz Campos", "luiz@example.com")).getResponse().getStatus())
                .isEqualTo(202);
        assertThat(list(admin, "?status=PENDING").get("totalElements").asInt()).isEqualTo(1);
    }

    @Test
    void decidingANonPendingRequestIs422AndAnUnknownOneIs404() throws Exception {
        Browser admin = admin();
        submit(visitor(), body("Luiz Campos", "luiz@example.com"));
        String id = pendingId(admin, "luiz@example.com");
        decide(admin, id, "approve", null);

        for (String action : new String[] {"approve", "reject"}) {
            anon.perform(post("/api/v1/admin/access-requests/" + id + "/" + action).session(admin.session)
                            .header("X-CSRF-TOKEN", admin.csrfToken))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        }
        anon.perform(post("/api/v1/admin/access-requests/" + java.util.UUID.randomUUID() + "/approve")
                        .session(admin.session).header("X-CSRF-TOKEN", admin.csrfToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void reasonOverFiveHundredCharactersIs400() throws Exception {
        Browser admin = admin();
        submit(visitor(), body("Luiz Campos", "luiz@example.com"));
        String id = pendingId(admin, "luiz@example.com");

        anon.perform(post("/api/v1/admin/access-requests/" + id + "/reject").session(admin.session)
                        .header("X-CSRF-TOKEN", admin.csrfToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"" + "x".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.violations[0].field").value("reason"));
        assertThat(jdbc.queryForObject("SELECT status FROM accounts WHERE id = ?::uuid", String.class, id))
                .isEqualTo("PENDING");
    }

    @Test
    void adminRoutesAreForbiddenToCommonUsersAndNeedLoginAndCsrf() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);
        Browser user = loginAs("fulano.tal", PASSWORD);
        String someId = java.util.UUID.randomUUID().toString();

        anon.perform(get("/api/v1/admin/access-requests")).andExpect(status().isUnauthorized());
        anon.perform(get("/api/v1/admin/access-requests").session(user.session)).andExpect(status().isForbidden());
        anon.perform(post("/api/v1/admin/access-requests/" + someId + "/approve").session(user.session)
                .header("X-CSRF-TOKEN", user.csrfToken)).andExpect(status().isForbidden());
        Browser admin = admin();
        anon.perform(post("/api/v1/admin/access-requests/" + someId + "/approve").session(admin.session))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminLinkedAccountsShowNoPhoneOrGenderAndTheDecidingAdmin() throws Exception {
        Browser admin = admin();
        submit(visitor(), body("Luiz Campos", "luiz@example.com"));
        decide(admin, pendingId(admin, "luiz@example.com"), "approve", null);

        JsonNode all = list(admin, "?status=APPROVED&size=100");

        JsonNode adm = null;
        for (JsonNode item : all.get("content")) {
            if (item.get("username").asText().equals("agrofluxo_adm")) {
                adm = item;
            }
        }
        assertThat(adm).isNotNull();
        assertThat(adm.get("phone").isNull()).isTrue();
        assertThat(adm.get("gender").isNull()).isTrue();
        assertThat(jdbc.queryForObject("SELECT decided_by FROM accounts WHERE username = 'luiz.campos'", Object.class))
                .isNotNull();
    }
}
