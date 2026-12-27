package com.irrigation.application.auth;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Limitador de tentativas de login em memória (Req 5.4). */
class LoginAttemptLimiterTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-27T12:00:00Z"));
    private final SecurityProperties.LoginThrottle settings =
            new SecurityProperties.LoginThrottle(3, 5, Duration.ofMinutes(15), Duration.ofMinutes(10));
    private final LoginAttemptLimiter limiter = new LoginAttemptLimiter(settings, clock);

    private void fail(String identifier, String ip, int times) {
        for (int i = 0; i < times; i++) {
            limiter.recordFailure(identifier, ip);
        }
    }

    @Test
    void belowTheLimitNothingIsBlocked() {
        fail("ana", "1.1.1.1", 2);

        assertThatCode(() -> limiter.assertAllowed("ana", "1.1.1.1")).doesNotThrowAnyException();
    }

    @Test
    void reachingThePairLimitBlocksThePairWithTheConfiguredDuration() {
        fail("ana", "1.1.1.1", 3);

        assertThatThrownBy(() -> limiter.assertAllowed("ana", "1.1.1.1"))
                .isInstanceOfSatisfying(TooManyLoginAttemptsException.class,
                        e -> assertThat(e.getRetryAfter()).isEqualTo(Duration.ofMinutes(10)));
    }

    @Test
    void identifierIsNormalizedAndNonexistentIdentifiersCountToo() {
        limiter.recordFailure("  ANA ", "1.1.1.1");
        limiter.recordFailure("ana", "1.1.1.1");
        limiter.recordFailure("Ana", "1.1.1.1");

        assertThatThrownBy(() -> limiter.assertAllowed("ana", "1.1.1.1"))
                .isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @Test
    void anotherIdentifierFromTheSameIpIsNotBlockedByThePairLimit() {
        fail("ana", "1.1.1.1", 3);

        assertThatCode(() -> limiter.assertAllowed("bia", "1.1.1.1")).doesNotThrowAnyException();
        assertThatCode(() -> limiter.assertAllowed("ana", "2.2.2.2")).doesNotThrowAnyException();
    }

    @Test
    void ipLimitBlocksEveryIdentifierFromThatIp() {
        fail("a", "1.1.1.1", 2);
        fail("b", "1.1.1.1", 2);
        fail("c", "1.1.1.1", 1);

        assertThatThrownBy(() -> limiter.assertAllowed("novo", "1.1.1.1"))
                .isInstanceOf(TooManyLoginAttemptsException.class);
        assertThatCode(() -> limiter.assertAllowed("novo", "9.9.9.9")).doesNotThrowAnyException();
    }

    @Test
    void successfulLoginResetsThePairCounter() {
        fail("ana", "1.1.1.1", 2);
        limiter.recordSuccess("ana", "1.1.1.1");
        fail("ana", "1.1.1.1", 2);

        assertThatCode(() -> limiter.assertAllowed("ana", "1.1.1.1")).doesNotThrowAnyException();
    }

    @Test
    void blockEndsAfterTheBlockDurationAndCountingStartsOver() {
        fail("ana", "1.1.1.1", 3);
        clock.advance(Duration.ofMinutes(10));

        assertThatCode(() -> limiter.assertAllowed("ana", "1.1.1.1")).doesNotThrowAnyException();
        // a contagem do par recomeçou do zero: uma falha não bloqueia (a do IP segue a janela: 3 + 1 < 5)
        fail("ana", "1.1.1.1", 1);
        assertThatCode(() -> limiter.assertAllowed("ana", "1.1.1.1")).doesNotThrowAnyException();
    }

    @Test
    void failuresOutsideTheWindowAreForgotten() {
        fail("ana", "1.1.1.1", 2);
        clock.advance(Duration.ofMinutes(16));
        fail("ana", "1.1.1.1", 2);

        assertThatCode(() -> limiter.assertAllowed("ana", "1.1.1.1")).doesNotThrowAnyException();
    }

    @Test
    void failuresDuringABlockDoNotExtendIt() {
        fail("ana", "1.1.1.1", 3);
        clock.advance(Duration.ofMinutes(5));
        fail("ana", "1.1.1.1", 1);

        assertThatThrownBy(() -> limiter.assertAllowed("ana", "1.1.1.1"))
                .isInstanceOfSatisfying(TooManyLoginAttemptsException.class,
                        e -> assertThat(e.getRetryAfter()).isEqualTo(Duration.ofMinutes(5)));
    }

    @Test
    void clearForgetsEverything() {
        fail("ana", "1.1.1.1", 3);
        limiter.clear();

        assertThatCode(() -> limiter.assertAllowed("ana", "1.1.1.1")).doesNotThrowAnyException();
    }

    @Test
    void errorMessageDoesNotRevealTheIdentifier() {
        fail("ana@example.com", "1.1.1.1", 3);

        assertThatThrownBy(() -> limiter.assertAllowed("ana@example.com", "1.1.1.1"))
                .hasMessageNotContaining("ana");
    }

    @Test
    void invalidSettingsAreRefused() {
        assertThatThrownBy(() -> new SecurityProperties.LoginThrottle(0, 5, Duration.ofMinutes(1), Duration.ofMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SecurityProperties.LoginThrottle(1, 5, Duration.ZERO, Duration.ofMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void wildcardCorsOriginIsRefused() {
        assertThatThrownBy(() -> new SecurityProperties.Cors(java.util.List.of("*"), Duration.ofHours(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SecurityProperties.Cors(java.util.List.of("https://*.exemplo.com"), Duration.ofHours(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new SecurityProperties.Cors(java.util.List.of(" http://localhost:5173 ", ""), Duration.ofHours(1))
                .allowedOrigins()).containsExactly("http://localhost:5173");
    }

    /** Relógio que avança sob controle do teste. */
    private static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
