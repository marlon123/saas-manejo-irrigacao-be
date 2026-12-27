package com.irrigation.application.auth;

import java.time.Duration;

/**
 * Login bloqueado por tentativas demais (Req 5.4). Mapeia para HTTP 429 com {@code Retry-After}.
 * A mensagem é genérica: não revela se o identificador existe.
 */
public class TooManyLoginAttemptsException extends RuntimeException {

    private final Duration retryAfter;

    public TooManyLoginAttemptsException(Duration retryAfter) {
        super("Muitas tentativas de login. Tente novamente mais tarde");
        this.retryAfter = retryAfter;
    }

    public Duration getRetryAfter() {
        return retryAfter;
    }
}
