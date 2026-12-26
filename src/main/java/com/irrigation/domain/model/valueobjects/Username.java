package com.irrigation.domain.model.valueobjects;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Nome de usuário (Req 2.4, 2.5): minúsculas, só {@code a-z}, {@code 0-9}, ponto e sublinhado.
 *
 * <p>O gerador monta {@code primeiro.ultimo} a partir do nome completo, sem acentos, ignorando
 * preposições e conectores ({@code da, de, do, das, dos, e}) como sobrenome. Se o nome já estiver
 * em uso ou for reservado, usa o menor sufixo livre a partir de 2.
 */
public record Username(String value) {

    /** Nome reservado do primeiro administrador (Req 2.10, 6.1). */
    public static final String RESERVED_ADMIN = "agrofluxo_adm";
    public static final int MAX_LENGTH = 255;

    private static final Pattern FORMAT = Pattern.compile("^[a-z0-9]+([._][a-z0-9]+)*$");
    private static final Set<String> CONNECTORS = Set.of("da", "de", "do", "das", "dos", "e");
    private static final int MAX_SUFFIX = 100_000;

    public Username {
        Objects.requireNonNull(value, "nome de usuário é obrigatório");
        if (value.length() > MAX_LENGTH || !FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException("nome de usuário em formato inválido");
        }
    }

    public static Username of(String value) {
        return new Username(value);
    }

    /**
     * Nome-base {@code primeiro.ultimo}. Para "Luiz Paulo da Silva Campos" devolve {@code luiz.campos}.
     *
     * @throws IllegalArgumentException se o nome não tiver nome e sobrenome
     */
    public static String baseFrom(String fullName) {
        Objects.requireNonNull(fullName, "nome completo é obrigatório");
        List<String> parts = new ArrayList<>();
        for (String token : fullName.strip().split("\\s+")) {
            String clean = clean(token);
            if (!clean.isEmpty()) {
                parts.add(clean);
            }
        }
        String surname = null;
        for (int i = parts.size() - 1; i >= 1; i--) {
            if (!CONNECTORS.contains(parts.get(i))) {
                surname = parts.get(i);
                break;
            }
        }
        if (surname == null) {
            throw new IllegalArgumentException("nome completo deve ter nome e sobrenome");
        }
        return parts.get(0) + "." + surname;
    }

    /**
     * Gera o nome livre: o nome-base, ou o menor sufixo a partir de 2 que não esteja em uso nem reservado.
     *
     * @param taken diz se um nome já existe (qualquer situação de conta, inclusive rejeitada)
     */
    public static Username generate(String fullName, Predicate<String> taken) {
        String base = baseFrom(fullName);
        for (int suffix = 1; suffix <= MAX_SUFFIX; suffix++) {
            String candidate = suffix == 1 ? base : base + suffix;
            if (!RESERVED_ADMIN.equals(candidate) && !taken.test(candidate)) {
                return new Username(candidate);
            }
        }
        throw new IllegalStateException("não há nome de usuário livre para o nome informado");
    }

    private static String clean(String token) {
        String withoutAccents = Normalizer.normalize(token, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return withoutAccents.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }
}
