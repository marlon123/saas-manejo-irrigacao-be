package com.irrigation.presentation.security;

import com.irrigation.support.SecurityIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Limite de tentativas de login (Req 5.4): 5 falhas por par identificador + IP e 20 por IP, bloqueio com 429,
 * mensagem genérica e {@code Retry-After}. O estado do limitador é zerado antes de cada teste.
 */
class LoginThrottleIntegrationTest extends SecurityIntegrationTest {

    private int loginStatus(String identifier, String password) throws Exception {
        return attemptLogin(visitor(), identifier, password).getResponse().getStatus();
    }

    @Test
    void sixthAttemptOfThePairIsBlockedEvenWithTheRightPassword() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);
        for (int i = 0; i < 5; i++) {
            assertThat(loginStatus("fulano.tal", "senha-errada-" + i)).isEqualTo(401);
        }

        MvcResult blocked = attemptLogin(visitor(), "fulano.tal", PASSWORD);

        assertThat(blocked.getResponse().getStatus()).isEqualTo(429);
        assertThat(blocked.getResponse().getContentType()).startsWith("application/problem+json");
        assertThat(Long.parseLong(blocked.getResponse().getHeader("Retry-After"))).isBetween(1L, 900L);
        assertThat(blocked.getResponse().getContentAsString()).doesNotContain("fulano")
                .contains("\"code\":\"TOO_MANY_LOGIN_ATTEMPTS\"");
    }

    @Test
    void blockedExistingAndNonexistentIdentifiersGetTheSameResponse() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);
        for (int i = 0; i < 5; i++) {
            loginStatus("fulano.tal", "errada-" + i);
            loginStatus("fantasma.x", "errada-" + i);
        }

        String existing = attemptLogin(visitor(), "fulano.tal", PASSWORD).getResponse().getContentAsString();
        String missing = attemptLogin(visitor(), "fantasma.x", PASSWORD).getResponse().getContentAsString();

        assertThat(attemptLogin(visitor(), "fantasma.x", PASSWORD).getResponse().getStatus()).isEqualTo(429);
        assertThat(missing).isEqualTo(existing);
    }

    @Test
    void anotherIdentifierFromTheSameIpStillWorksAfterThePairIsBlocked() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);
        approvedUser("beltrano.silva", "beltrano@example.com", PASSWORD);
        for (int i = 0; i < 5; i++) {
            loginStatus("fulano.tal", "errada-" + i);
        }

        assertThat(loginStatus("fulano.tal", PASSWORD)).isEqualTo(429);
        assertThat(loginStatus("beltrano.silva", PASSWORD)).isEqualTo(200);
    }

    @Test
    void successfulLoginResetsThePairCounter() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);
        for (int round = 0; round < 3; round++) {
            for (int i = 0; i < 4; i++) {
                assertThat(loginStatus("fulano.tal", "errada-" + i)).isEqualTo(401);
            }
            assertThat(loginStatus("fulano.tal", PASSWORD)).isEqualTo(200);
        }
    }

    @Test
    void ipLimitBlocksEveryIdentifierAfterTwentyFailures() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);
        for (int i = 0; i < 20; i++) {
            assertThat(loginStatus("alvo" + i + ".x", "errada")).isEqualTo(401);
        }

        assertThat(loginStatus("fulano.tal", PASSWORD)).isEqualTo(429);
    }
}
