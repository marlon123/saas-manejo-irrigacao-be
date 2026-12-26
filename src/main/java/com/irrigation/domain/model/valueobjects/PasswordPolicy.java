package com.irrigation.domain.model.valueobjects;

import java.nio.charset.StandardCharsets;

/**
 * Regra de senha em texto puro (Req 2.3): de 8 a 72 bytes em UTF-8 (limite do BCrypt), sem regras de composição.
 * Vale para a solicitação de acesso e para a senha do administrador (Req 6.1).
 */
public final class PasswordPolicy {

    public static final int MIN_BYTES = 8;
    public static final int MAX_BYTES = 72;

    private PasswordPolicy() {
    }

    public static boolean isValid(String password) {
        if (password == null) {
            return false;
        }
        int bytes = password.getBytes(StandardCharsets.UTF_8).length;
        return bytes >= MIN_BYTES && bytes <= MAX_BYTES;
    }

    /** Falha sem repetir a senha na mensagem. */
    public static void requireValid(String password) {
        if (!isValid(password)) {
            throw new IllegalArgumentException(
                    "senha deve ter de " + MIN_BYTES + " a " + MAX_BYTES + " bytes em UTF-8");
        }
    }
}
