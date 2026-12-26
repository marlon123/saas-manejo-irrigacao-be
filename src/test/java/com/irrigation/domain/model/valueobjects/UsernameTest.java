package com.irrigation.domain.model.valueobjects;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Geração do nome de usuário (Req 2.4, 2.5). */
class UsernameTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Luiz Paulo da Silva Campos | luiz.campos",
            "  Maria   de   Souza  | maria.souza",
            "João D'Ávila | joao.davila",
            "José Antônio Çelik | jose.celik",
            "Ana Maria dos Santos e | ana.santos",
            "Pedro e Paulo | pedro.paulo",
            "ÁLVARO Müller | alvaro.muller",
            "Ana Silva-Costa | ana.silvacosta",
            "Da Silva | da.silva"
    })
    void baseUsesFirstNameAndLastSurname(String fullName, String expected) {
        assertThat(Username.baseFrom(fullName)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Maria", "  Maria  ", "Maria de", "Maria da e", "Maria ???"})
    void singleWordNameIsRejected(String fullName) {
        assertThatThrownBy(() -> Username.baseFrom(fullName)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void freeBaseIsUsedWithoutSuffix() {
        assertThat(Username.generate("Luiz Campos", name -> false).value()).isEqualTo("luiz.campos");
    }

    @Test
    void smallestFreeSuffixFromTwoIsUsed() {
        Set<String> taken = Set.of("luiz.campos", "luiz.campos2", "luiz.campos4");
        assertThat(Username.generate("Luiz Campos", taken::contains).value()).isEqualTo("luiz.campos3");
    }

    @Test
    void takenBaseGetsSuffixTwoFirst() {
        assertThat(Username.generate("Luiz Campos", "luiz.campos"::equals).value()).isEqualTo("luiz.campos2");
    }

    @Test
    void reservedAdminNameIsNeverGenerated() {
        // o nome-base nunca vira "agrofluxo_adm" (tem ponto), mas o gerador também o recusa como candidato
        assertThat(Username.generate("Agrofluxo Adm", name -> false).value()).isEqualTo("agrofluxo.adm");
        assertThat(Username.RESERVED_ADMIN).isEqualTo("agrofluxo_adm");
        assertThat(new Username(Username.RESERVED_ADMIN).value()).isEqualTo("agrofluxo_adm");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Luiz.Campos", "luiz campos", "luiz..campos", ".luiz", "luiz.", "luiz-campos", "luíz"})
    void invalidUsernameIsRejected(String value) {
        assertThatThrownBy(() -> new Username(value)).isInstanceOf(IllegalArgumentException.class);
    }
}
