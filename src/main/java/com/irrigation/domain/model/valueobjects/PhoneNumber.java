package com.irrigation.domain.model.valueobjects;

import java.util.Objects;

/**
 * Telefone brasileiro com DDD, guardado só com dígitos (Req 2.3): 10 ou 11 dígitos.
 * Aceita máscara e o prefixo {@code +55}.
 */
public record PhoneNumber(String digits) {

    private static final String COUNTRY_CODE = "55";

    public PhoneNumber {
        Objects.requireNonNull(digits, "telefone é obrigatório");
        digits = normalize(digits);
        if (digits.length() != 10 && digits.length() != 11) {
            throw new IllegalArgumentException("telefone deve ter DDD e 10 ou 11 dígitos");
        }
    }

    public static PhoneNumber of(String raw) {
        return new PhoneNumber(raw);
    }

    /** Tira máscara e prefixo +55. Sem o "+", só tira o 55 quando o total (12 ou 13 dígitos) não cabe num número nacional. */
    private static String normalize(String raw) {
        String trimmed = raw.strip();
        String onlyDigits = trimmed.replaceAll("\\D", "");
        boolean explicitCountryCode = trimmed.startsWith("+" + COUNTRY_CODE);
        boolean implicitCountryCode = (onlyDigits.length() == 12 || onlyDigits.length() == 13)
                && onlyDigits.startsWith(COUNTRY_CODE);
        if (explicitCountryCode || implicitCountryCode) {
            return onlyDigits.substring(COUNTRY_CODE.length());
        }
        return onlyDigits;
    }
}
