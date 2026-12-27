package com.irrigation.presentation.security;

import com.irrigation.support.SecurityIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Fora do perfil {@code dev} a aplicação exige HTTPS e envia HSTS (Req 4.4). */
@SpringBootTest(properties = "app.security.require-https=true")
class RequireHttpsIntegrationTest extends SecurityIntegrationTest {

    @Test
    void plainHttpIsRedirectedToHttps() throws Exception {
        anon.perform(get("/api/v1/health"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://localhost/api/v1/health"));
    }

    @Test
    void httpsRequestsWorkAndCarryHsts() throws Exception {
        anon.perform(get("/api/v1/health").secure(true))
                .andExpect(status().isOk())
                .andExpect(header().string("Strict-Transport-Security",
                        org.hamcrest.Matchers.containsString("max-age=")));
    }
}
