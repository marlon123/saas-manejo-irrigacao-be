package com.irrigation.domain.model.valueobjects;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Propriedades do gerador de nome de usuário: determinismo, formato e unicidade (Req 2.4, 2.5). */
class UsernameGeneratorPropertyTest {

    @Provide
    Arbitrary<String> fullNames() {
        // palavra começa com letra e tem 3+ caracteres, então nunca vira conector nem fica vazia após a limpeza
        Arbitrary<String> letter = Arbitraries.strings().withCharRange('a', 'z').withCharRange('A', 'Z')
                .ofLength(1);
        Arbitrary<String> rest = Arbitraries.strings()
                .withCharRange('a', 'z').withCharRange('A', 'Z')
                .withChars('á', 'é', 'ç', 'ã', 'ô', 'Ü', '\'', '-')
                .ofMinLength(2).ofMaxLength(11);
        Arbitrary<String> word = Combinators.combine(letter, rest).as((l, r) -> l + r)
                .filter(w -> !Set.of("dos", "das").contains(w.toLowerCase()));
        Arbitrary<String> connector = Arbitraries.of("da", "de", "do", "das", "dos", "e");
        Arbitrary<String> anyPart = Arbitraries.oneOf(word, connector);
        return Combinators.combine(word, anyPart.list().ofMaxSize(3), word)
                .as((first, middle, last) -> first + " " + String.join(" ", middle) + " " + last);
    }

    @Property
    void generatedNameIsDeterministicAndWellFormed(@ForAll("fullNames") String fullName) {
        Username first = Username.generate(fullName, name -> false);
        Username second = Username.generate(fullName, name -> false);

        assertThat(first).isEqualTo(second);
        assertThat(first.value()).matches("[a-z0-9]+([._][a-z0-9]+)*");
    }

    @Property
    void generatedNameIsNeverInTheTakenSet(@ForAll("fullNames") String fullName,
                                           @ForAll("takenCounts") int alreadyTaken) {
        Set<String> taken = new HashSet<>();
        for (int i = 0; i < alreadyTaken; i++) {
            taken.add(Username.generate(fullName, taken::contains).value());
        }

        Username next = Username.generate(fullName, taken::contains);

        assertThat(taken).doesNotContain(next.value());
        assertThat(taken).hasSize(alreadyTaken);
    }

    @Property
    void repeatedGenerationYieldsUniqueNamesWithSequentialSuffixes(@ForAll("fullNames") String fullName) {
        Set<String> taken = new HashSet<>();
        String base = Username.baseFrom(fullName);
        for (int i = 1; i <= 5; i++) {
            taken.add(Username.generate(fullName, taken::contains).value());
        }
        assertThat(taken).containsExactlyInAnyOrder(base, base + "2", base + "3", base + "4", base + "5");
    }

    @Provide
    Arbitrary<Integer> takenCounts() {
        return Arbitraries.integers().between(0, 8);
    }
}
