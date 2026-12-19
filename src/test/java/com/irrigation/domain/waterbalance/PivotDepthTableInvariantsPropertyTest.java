package com.irrigation.domain.waterbalance;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.PropertyDefaults;
import net.jqwik.api.Provide;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@PropertyDefaults(tries = 200)
class PivotDepthTableInvariantsPropertyTest {

    // Feature: center-pivot-irrigation-timing, Property 1: Validação da tabela na construção
    /** **Validates: Requirements 1.4, 1.5** */
    @Property
    void tableIsAcceptedExactlyWhenOrderInvariantsHold(@ForAll("rowLists") List<PivotConfiguration> rows) {
        if (oracleAccepts(rows)) {
            PivotDepthTable table = PivotDepthTable.of(rows);
            assertThat(table.rows()).isEqualTo(rows);
            assertThat(table.max()).isEqualTo(rows.get(rows.size() - 1));
        } else {
            assertThatThrownBy(() -> PivotDepthTable.of(rows)).isInstanceOf(IllegalStateException.class);
        }
    }

    /** Oráculo independente: não vazia; velocidade cai, lâmina e tempo sobem a cada par vizinho. */
    private static boolean oracleAccepts(List<PivotConfiguration> rows) {
        if (rows.isEmpty()) {
            return false;
        }
        for (int i = 1; i < rows.size(); i++) {
            PivotConfiguration a = rows.get(i - 1);
            PivotConfiguration b = rows.get(i);
            boolean speedFalls = b.speedPercent() < a.speedPercent();
            boolean depthRises = a.depthMm().compareTo(b.depthMm()) < 0;
            boolean lapRises = a.lapTimeHours().compareTo(b.lapTimeHours()) < 0;
            if (!(speedFalls && depthRises && lapRises)) {
                return false;
            }
        }
        return true;
    }

    @Provide
    Arbitrary<List<PivotConfiguration>> rowLists() {
        return Arbitraries.oneOf(freeLists(), monotoneLists());
    }

    private Arbitrary<PivotConfiguration> config() {
        Arbitrary<Integer> speed = Arbitraries.integers().between(1, 6);
        Arbitrary<BigDecimal> depth = Arbitraries.integers().between(1, 6).map(v -> BigDecimal.valueOf(v, 1));
        Arbitrary<BigDecimal> lap = Arbitraries.integers().between(1, 6).map(v -> BigDecimal.valueOf(v, 2));
        return net.jqwik.api.Combinators.combine(speed, depth, lap).as(PivotConfiguration::new);
    }

    /** Listas livres (inclusive vazia, repetições e ordem qualquer). */
    private Arbitrary<List<PivotConfiguration>> freeLists() {
        return config().list().ofMinSize(0).ofMaxSize(4);
    }

    /** Listas estritamente monotônicas na ordem válida, com no máximo uma linha trocada de lugar às vezes. */
    private Arbitrary<List<PivotConfiguration>> monotoneLists() {
        return Arbitraries.integers().between(1, 8).flatMap(size ->
                Arbitraries.integers().between(0, 2).map(variant -> {
                    List<PivotConfiguration> list = new ArrayList<>();
                    for (int i = 0; i < size; i++) {
                        int speed = 100 - i * 10;
                        BigDecimal depth = BigDecimal.valueOf(20 + i * 5L, 1);
                        BigDecimal lap = BigDecimal.valueOf(100 + i * 10L, 2);
                        list.add(new PivotConfiguration(speed, depth, lap));
                    }
                    if (variant == 1 && size > 1) {
                        // repete a última linha
                        list.add(list.get(list.size() - 1));
                    } else if (variant == 2 && size > 1) {
                        // inverte a ordem
                        java.util.Collections.reverse(list);
                    }
                    return list;
                }));
    }
}
