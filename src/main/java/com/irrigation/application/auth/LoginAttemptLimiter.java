package com.irrigation.application.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Limita tentativas de login com falha (Req 5.4), em memória.
 *
 * <p>Duas contagens: por par (identificador normalizado + IP) e por IP, com limite maior. Identificadores
 * inexistentes contam como os existentes, para a resposta não revelar a conta. Ao atingir o limite dentro
 * da janela, o bloqueio dura o tempo configurado e a contagem recomeça. Login com sucesso zera só o par.
 *
 * <p>O estado se perde ao reiniciar e não vale para várias instâncias (consequência registrada no ADR-010).
 * Contagens sem bloqueio nem falhas recentes são descartadas aos poucos para a memória não crescer sem limite.
 */
public class LoginAttemptLimiter {

    private static final int MAX_IDENTIFIER_LENGTH = 254;
    private static final int SWEEP_EVERY_OPERATIONS = 1_000;

    private final SecurityProperties.LoginThrottle settings;
    private final Clock clock;
    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final AtomicInteger operations = new AtomicInteger();

    public LoginAttemptLimiter(SecurityProperties.LoginThrottle settings, Clock clock) {
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * Roda antes da autenticação.
     *
     * @throws TooManyLoginAttemptsException se o par ou o IP estiver bloqueado
     */
    public void assertAllowed(String identifier, String ip) {
        Instant now = clock.instant();
        Duration pairRemaining = remaining(buckets.get(pairKey(identifier, ip)), now);
        Duration ipRemaining = remaining(buckets.get(ipKey(ip)), now);
        Duration remaining = pairRemaining.compareTo(ipRemaining) >= 0 ? pairRemaining : ipRemaining;
        if (!remaining.isZero()) {
            throw new TooManyLoginAttemptsException(remaining);
        }
    }

    /** Registra uma falha de autenticação (identificador existente ou não). */
    public void recordFailure(String identifier, String ip) {
        sweepSometimes();
        Instant now = clock.instant();
        record(pairKey(identifier, ip), settings.maxFailuresPerIdentifierAndIp(), now);
        record(ipKey(ip), settings.maxFailuresPerIp(), now);
    }

    /** Login com sucesso: zera a contagem do par. A contagem do IP segue a janela. */
    public void recordSuccess(String identifier, String ip) {
        buckets.remove(pairKey(identifier, ip));
    }

    /** Descarta todo o estado (uso em testes). */
    public void clear() {
        buckets.clear();
    }

    private void record(String key, int limit, Instant now) {
        buckets.compute(key, (k, bucket) -> {
            Bucket current = bucket == null ? new Bucket() : bucket;
            current.register(now, limit, settings);
            return current;
        });
    }

    private Duration remaining(Bucket bucket, Instant now) {
        if (bucket == null) {
            return Duration.ZERO;
        }
        return bucket.blockedFor(now);
    }

    private void sweepSometimes() {
        if (operations.incrementAndGet() % SWEEP_EVERY_OPERATIONS != 0) {
            return;
        }
        Instant now = clock.instant();
        buckets.entrySet().removeIf(entry -> entry.getValue().isIdle(now, settings.window()));
    }

    private static String pairKey(String identifier, String ip) {
        String normalized = identifier == null ? "" : identifier.strip().toLowerCase(Locale.ROOT);
        if (normalized.length() > MAX_IDENTIFIER_LENGTH) {
            normalized = normalized.substring(0, MAX_IDENTIFIER_LENGTH);
        }
        return "pair|" + normalized + "|" + ip;
    }

    private static String ipKey(String ip) {
        return "ip|" + ip;
    }

    /** Falhas recentes e fim do bloqueio de uma chave. Acessado só dentro de {@code compute} ou sincronizado. */
    private static final class Bucket {

        private final Deque<Instant> failures = new ArrayDeque<>();
        private Instant blockedUntil;

        synchronized void register(Instant now, int limit, SecurityProperties.LoginThrottle settings) {
            if (blockedUntil != null && now.isBefore(blockedUntil)) {
                return;
            }
            Instant windowStart = now.minus(settings.window());
            while (!failures.isEmpty() && failures.peekFirst().isBefore(windowStart)) {
                failures.removeFirst();
            }
            failures.addLast(now);
            if (failures.size() >= limit) {
                blockedUntil = now.plus(settings.blockDuration());
                failures.clear();
            }
        }

        synchronized Duration blockedFor(Instant now) {
            if (blockedUntil == null || !now.isBefore(blockedUntil)) {
                return Duration.ZERO;
            }
            return Duration.between(now, blockedUntil);
        }

        synchronized boolean isIdle(Instant now, Duration window) {
            boolean blocked = blockedUntil != null && now.isBefore(blockedUntil);
            Instant last = failures.peekLast();
            return !blocked && (last == null || last.isBefore(now.minus(window)));
        }
    }
}
