package com.irrigation.domain.model.enums;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Conversão e conjunto de valores de {@link ManagementPlanIrrigationSystem} (Req 10.1, 10.2). */
class ManagementPlanIrrigationSystemTest {

    @Test
    void parseAcceptsTheTwoValidNames() {
        assertThat(ManagementPlanIrrigationSystem.parse("SPRINKLER")).isEqualTo(ManagementPlanIrrigationSystem.SPRINKLER);
        assertThat(ManagementPlanIrrigationSystem.parse("CENTER_PIVOT")).isEqualTo(ManagementPlanIrrigationSystem.CENTER_PIVOT);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"sprinkler", " SPRINKLER", "DRIP"})
    void parseRejectsNullEmptyCaseVariantsBlanksAndOtherTypes(String value) {
        assertThatThrownBy(() -> ManagementPlanIrrigationSystem.parse(value))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("valor inválido; use SPRINKLER ou CENTER_PIVOT");
    }

    @Test
    void hasExactlyTwoValues() {
        assertThat(ManagementPlanIrrigationSystem.values())
                .containsExactly(ManagementPlanIrrigationSystem.SPRINKLER, ManagementPlanIrrigationSystem.CENTER_PIVOT);
    }

    @Test
    void isNotTheLegacyAreaIrrigationSystemType() {
        assertThat((Class<?>) ManagementPlanIrrigationSystem.class).isNotEqualTo(IrrigationSystemType.class);
        assertThat(ManagementPlanIrrigationSystem.values()).extracting(Enum::name)
                .doesNotContain("DRIP", "FURROW");
    }
}
