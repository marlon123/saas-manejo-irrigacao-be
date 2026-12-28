package com.irrigation.presentation.security;

/**
 * Códigos estáveis das respostas de segurança, enviados na propriedade {@code code} do Problem Details. O frontend
 * os usa para distinguir casos que compartilham o mesmo status HTTP, sem depender do texto de {@code detail}
 * (que pode mudar):
 *
 * <ul>
 *   <li>401: {@link #INVALID_CREDENTIALS} (login recusado) ou {@link #UNAUTHENTICATED} (sem sessão ou sessão expirada);</li>
 *   <li>403: {@link #CSRF_INVALID} (token CSRF ausente ou inválido) ou {@link #ACCESS_DENIED} (papel insuficiente);</li>
 *   <li>429: {@link #TOO_MANY_LOGIN_ATTEMPTS}.</li>
 * </ul>
 */
public final class ProblemCodes {

    /** Nome da propriedade no corpo da resposta. */
    public static final String PROPERTY = "code";

    public static final String UNAUTHENTICATED = "UNAUTHENTICATED";
    public static final String INVALID_CREDENTIALS = "INVALID_CREDENTIALS";
    public static final String ACCESS_DENIED = "ACCESS_DENIED";
    public static final String CSRF_INVALID = "CSRF_INVALID";
    public static final String TOO_MANY_LOGIN_ATTEMPTS = "TOO_MANY_LOGIN_ATTEMPTS";

    private ProblemCodes() {
    }
}
