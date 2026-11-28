package com.irrigation.domain.model.valueobjects;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Faixa e conversão do {@link MinIrrigationInterval} (TR, inteiro de 1 a 10 dias). */
class MinIrrigationIntervalTest {

    @Test
    void constructorAcceptsTheBoundaries() {
        assertThat(new MinIrrigationInterval(1).value()).isEqualTo(1);
        assertThat(new MinIrrigationInterval(10).value()).isEqualTo(10);
    }

    @Test
    void constructorRejectsValuesOutsideOneToTen() {
        for (int invalid : new int[]{Integer.MIN_VALUE, -1, 0, 11, Integer.MAX_VALUE}) {
            assertThatThrownBy(() -> new MinIrrigationInterval(invalid))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("1 a 10");
        }
    }

    @Test
    void fromDecimalAcceptsIntegersAndZeroFractions() {
        assertThat(MinIrrigationInterval.fromDecimal(new BigDecimal("4")).value()).isEqualTo(4);
        assertThat(MinIrrigationInterval.fromDecimal(new BigDecimal("4.0")).value()).isEqualTo(4);
        assertThat(MinIrrigationInterval.fromDecimal(new BigDecimal("10.000")).value()).isEqualTo(10);
        assertThat(MinIrrigationInterval.fromDecimal(new BigDecimal("1")).value()).isEqualTo(1);
        assertThat(MinIrrigationInterval.fromDecimal(new BigDecimal("1E+1")).value()).isEqualTo(10);
    }

    @Test
    void fromDecimalRejectsFractionsAndOutOfRangeValues() {
        for (String invalid : new String[]{"0", "0.99", "10.01", "11", "2.5", "4.0001", "-3"}) {
            assertThatThrownBy(() -> MinIrrigationInterval.fromDecimal(new BigDecimal(invalid)))
                    .as("TR %s", invalid)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void fromDecimalRejectsHugeValuesWithoutArithmeticException() {
        for (String huge : new String[]{"1E+400", "-1E+400", "99999999999999999999999999"}) {
            assertThatThrownBy(() -> MinIrrigationInterval.fromDecimal(new BigDecimal(huge)))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void fromDecimalRejectsNull() {
        assertThatThrownBy(() -> MinIrrigationInterval.fromDecimal(null)).isInstanceOf(NullPointerException.class);
    }
}
