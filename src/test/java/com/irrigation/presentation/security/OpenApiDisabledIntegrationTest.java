package com.irrigation.presentation.security;

import com.irrigation.support.SecurityIntegrationTest;
import com.irrigation.support.TestUsers;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A documentação OpenAPI não fica pública nem ativa fora do perfil {@code dev} (Req 3.1). */
@SpringBootTest(properties = {"springdoc.api-docs.enabled=false", "springdoc.swagger-ui.enabled=false"})
class OpenApiDisabledIntegrationTest extends SecurityIntegrationTest {

    @Test
    void documentationIsNotPublicWhenDisabled() throws Exception {
        anon.perform(get("/v3/api-docs")).andExpect(status().isUnauthorized());
        anon.perform(get("/swagger-ui.html")).andExpect(status().isUnauthorized());
    }

    @Test
    void documentationIsNotServedEvenToAuthenticatedUsers() throws Exception {
        anon.perform(get("/v3/api-docs").with(user(TestUsers.ADMIN))).andExpect(status().isForbidden());
    }
}
