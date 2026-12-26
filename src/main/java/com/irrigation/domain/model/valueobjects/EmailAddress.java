package com.irrigation.domain.model.valueobjects;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Email normalizado (espaços das pontas removidos, minúsculas) e com formato válido (Req 2.3).
 * Normalizar de novo um valor já normalizado não o altera.
 */
public record EmailAddress(String value) {

    public static final int MAX_LENGTH = 254;
    private static final int MAX_LOCAL_LENGTH = 64;
    private static final Pattern FORMAT = Pattern.compile(
            "^[a-z0-9!#$%&'*+/=?^_`{|}~-]+(\\.[a-z0-9!#$%&'*+/=?^_`{|}~-]+)*"
                    + "@[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$");

    public EmailAddress {
        Objects.requireNonNull(value, "email é obrigatório");
        value = value.strip().toLowerCase(Locale.ROOT);
        if (value.isEmpty()) {
            throw new IllegalArgumentException("email é obrigatório");
        }
        if (value.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("email deve ter no máximo " + MAX_LENGTH + " caracteres");
        }
        if (!FORMAT.matcher(value).matches() || value.indexOf('@') > MAX_LOCAL_LENGTH) {
            throw new IllegalArgumentException("email em formato inválido");
        }
    }

    public static EmailAddress of(String raw) {
        return new EmailAddress(raw);
    }
}
