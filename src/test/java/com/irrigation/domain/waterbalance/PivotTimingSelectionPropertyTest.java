package com.irrigation.domain.waterbalance;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.PropertyDefaults;
import net.jqwik.api.Provide;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Propriedades 2 a 6 da seleção do pivô central. O oráculo é uma tabela literal própria do teste
 * (velocidade, lâmina, tempo) com filtro e {@code findFirst}, sem usar o calculador nem a
 * {@link PivotDepthTable}.
 */
@PropertyDefaults(tries = 200)
class PivotTimingSelectionPropertyTest {

    private record Row(int speed, String depth, String lap) {}

    private static final List<Row> ORACLE_TABLE = List.of(
            new Row(100, "2.2", "7.44"), new Row(95, "2.3", "7.83"), new Row(90, "2.4", "8.27"),
            new Row(85, "2.6", "8.75"), new Row(80, "2.8", "9.30"), new Row(75, "2.9", "9.92"),
            new Row(70, "3.1", "10.63"), new Row(65, "3.4", "11.45"), new Row(60, "3.7", "12.40"),
            new Row(55, "4.0", "13.53"), new Row(50, "4.4", "14.88"), new Row(45, "4.9", "16.53"),
            new Row(40, "5.5", "18.60"), new Row(35, "6.3", "21.26"), new Row(30, "7.3", "24.80"),
            new Row(25, "8.8", "29.76"), new Row(20, "11.0", "37.20"), new Row(15, "14.7", "49.60"),
            new Row(10, "22.0", "74.40"));

    private static final BigDecimal MAX_DEPTH = new BigDecimal("22.0");

    private final PivotTimingCalculator calculator = new PivotTimingCalculator(PivotDepthTable.standard());

    private static BigDecimal round1(BigDecimal v) {
        return v.setScale(1, RoundingMode.HALF_UP);
    }

    private static int oracleIndex(BigDecimal dh) {
        BigDecimal rounded = round1(dh);
        for (int i = 0; i < ORACLE_TABLE.size(); i++) {
            if (new BigDecimal(ORACLE_TABLE.get(i).depth()).compareTo(rounded) >= 0) {
                return i;
            }
        }
        return -1;
    }

    private static boolean sameConfiguration(PivotConfiguration c, Row r) {
        return c.speedPercent() == r.speed()
                && c.depthMm().equals(new BigDecimal(r.depth()))
                && c.lapTimeHours().equals(new BigDecimal(r.lap()));
    }

    // Feature: center-pivot-irrigation-timing, Property 2: Seleção da primeira configuração que cobre o DH
    /** **Validates: Requirements 2.1, 2.5, 2.7, 2.8, 2.10** */
    @Property
    void selectsFirstConfigurationCoveringDh(@ForAll("coveredDh") BigDecimal dh) {
        int expected = oracleIndex(dh);
        assertThat(expected).isGreaterThanOrEqualTo(0);
        BigDecimal rounded = round1(dh);

        PivotTimingResult result = calculator.select(dh);

        assertThat(result.status()).isEqualTo(PivotTimingStatus.CONFIGURATION_FOUND);
        assertThat(sameConfiguration(result.configuration(), ORACLE_TABLE.get(expected))).isTrue();
        if (expected > 0) {
            assertThat(new BigDecimal(ORACLE_TABLE.get(expected - 1).depth())).isLessThan(rounded);
        }
        int maxSpeedCovering = ORACLE_TABLE.stream()
                .filter(r -> new BigDecimal(r.depth()).compareTo(rounded) >= 0)
                .mapToInt(Row::speed)
                .max()
                .orElseThrow();
        assertThat(result.speedPercent()).isEqualTo(maxSpeedCovering);
        assertThat(calculator.select(dh)).isEqualTo(result);
    }

    // Feature: center-pivot-irrigation-timing, Property 3: Invariância sob o arredondamento a 1 casa
    /** **Validates: Requirements 2.2, 2.3** */
    @Property
    void selectionIsInvariantUnderRounding(@ForAll("positiveDh") BigDecimal dh) {
        BigDecimal rounded = round1(dh);
        if (rounded.signum() == 0) {
            // DH positivo < 0,05 arredonda para 0,0, que o calculador rejeita como entrada (Req 2.6).
            // A invariância vale em relação à primeira linha da tabela.
            assertThat(sameConfiguration(calculator.select(dh).configuration(), ORACLE_TABLE.get(0))).isTrue();
        } else {
            assertThat(calculator.select(dh)).isEqualTo(calculator.select(rounded));
        }
    }

    /** **Validates: Requirements 2.2, 2.3** */
    @Example
    void roundingBoundaryExamples() {
        assertThat(calculator.select(new BigDecimal("2.25"))).isEqualTo(calculator.select(new BigDecimal("2.3")));
        assertThat(calculator.select(new BigDecimal("2.2499"))).isEqualTo(calculator.select(new BigDecimal("2.2")));
    }

    // Feature: center-pivot-irrigation-timing, Property 4: Monotonicidade da seleção
    /** **Validates: Requirements 2.9** */
    @Property
    void selectionIsMonotonic(@ForAll("positiveDh") BigDecimal a, @ForAll("positiveDh") BigDecimal b) {
        BigDecimal dh1 = a.min(b);
        BigDecimal dh2 = a.max(b);

        PivotTimingResult r1 = calculator.select(dh1);
        PivotTimingResult r2 = calculator.select(dh2);

        assertThat(r1.speedPercent()).isGreaterThanOrEqualTo(r2.speedPercent());
        assertThat(r1.lapTimeHours()).isLessThanOrEqualTo(r2.lapTimeHours());
    }

    // Feature: center-pivot-irrigation-timing, Property 5: Partição do status e configuração máxima
    /** **Validates: Requirements 3.1, 3.3, 3.6, 3.7** */
    @Property
    void statusPartitionAndMaximumConfiguration(@ForAll("positiveDh") BigDecimal dh) {
        boolean covered = round1(dh).compareTo(MAX_DEPTH) <= 0;

        PivotTimingResult result = calculator.select(dh);

        if (covered) {
            assertThat(result.status()).isEqualTo(PivotTimingStatus.CONFIGURATION_FOUND);
        } else {
            assertThat(result.status()).isEqualTo(PivotTimingStatus.REIRRIGATION_REQUIRED);
            Row max = ORACLE_TABLE.get(ORACLE_TABLE.size() - 1);
            assertThat(sameConfiguration(result.configuration(), max)).isTrue();
            assertThat(result.speedPercent()).isEqualTo(10);
            assertThat(result.depthMm()).isEqualTo(new BigDecimal("22.0"));
            assertThat(result.lapTimeHours()).isEqualTo(new BigDecimal("74.40"));
        }
    }

    // Feature: center-pivot-irrigation-timing, Property 6: DH não positivo é rejeitado
    /** **Validates: Requirements 2.6** */
    @Property
    void nonPositiveDhIsRejected(@ForAll("nonPositiveDh") BigDecimal dh) {
        assertThatThrownBy(() -> calculator.select(dh)).isInstanceOf(IllegalArgumentException.class);
    }

    private static Arbitrary<BigDecimal> scaled(long min, long max) {
        return Arbitraries.longs().between(min, max).map(v -> BigDecimal.valueOf(v, 4));
    }

    /** DH em [0,0001; 22,0499]. */
    private static Arbitrary<BigDecimal> lowRange() {
        return scaled(1, 220_499);
    }

    /** DH em [22,05; 10000]. */
    private static Arbitrary<BigDecimal> highRange() {
        return scaled(220_500, 100_000_000L);
    }

    @Provide
    Arbitrary<BigDecimal> coveredDh() {
        return lowRange();
    }

    @Provide
    Arbitrary<BigDecimal> positiveDh() {
        return Arbitraries.frequencyOf(
                net.jqwik.api.Tuple.of(3, lowRange()),
                net.jqwik.api.Tuple.of(2, highRange()),
                net.jqwik.api.Tuple.of(1, Arbitraries.integers().between(1, 2200)
                        .map(v -> BigDecimal.valueOf(v, 2))));
    }

    @Provide
    Arbitrary<BigDecimal> nonPositiveDh() {
        return scaled(-100_000_000L, 0);
    }
}
