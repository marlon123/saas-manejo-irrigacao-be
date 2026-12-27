package com.irrigation.presentation.security;

import com.irrigation.support.SecurityIntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Logs sem senha, cookie, token CSRF nem email completo (Req 7.4), nos fluxos de login com e sem sucesso. */
@ExtendWith(OutputCaptureExtension.class)
class SensitiveDataInLogsIntegrationTest extends SecurityIntegrationTest {

    @Test
    void loginFlowsLeaveNoSensitiveDataInTheLogs(CapturedOutput output) throws Exception {
        approvedUser("fulano.tal", "fulano.secreto@example.com", "SENHA-CERTA-LOG-777");
        Browser failing = visitor();
        attemptLogin(failing, "fulano.secreto@example.com", "SENHA-ERRADA-LOG-888");
        attemptLogin(visitor(), "inexistente.log@example.com", "SENHA-OUTRA-LOG-999");
        Browser browser = visitor();
        MvcResult ok = attemptLogin(browser, "fulano.secreto@example.com", "SENHA-CERTA-LOG-777");
        String loginToken = json(ok).get("csrf").get("token").asText();
        String sessionId = browser.session.getId();
        anon.perform(get("/api/v1/auth/me").session(browser.session));
        for (int i = 0; i < 6; i++) {
            attemptLogin(visitor(), "fulano.secreto@example.com", "SENHA-ERRADA-LOG-" + i);
        }

        String logs = output.getAll();
        assertThat(logs).doesNotContain("SENHA-CERTA-LOG-777")
                .doesNotContain("SENHA-ERRADA-LOG-888")
                .doesNotContain("SENHA-OUTRA-LOG-999")
                .doesNotContain("SENHA-ERRADA-LOG-")
                .doesNotContain("{bcrypt}")
                .doesNotContain("fulano.secreto@example.com")
                .doesNotContain("inexistente.log@example.com")
                .doesNotContain(loginToken)
                .doesNotContain(failing.csrfToken)
                .doesNotContain(sessionId);
    }
}
