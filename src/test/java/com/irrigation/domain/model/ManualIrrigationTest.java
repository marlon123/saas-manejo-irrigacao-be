package com.irrigation.domain.model;

import com.irrigation.domain.model.valueobjects.ManualIrrigationDepth;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Irrigação manual (IM) no domínio: mensagens do value object e invariantes do agregado (tarefa 6.5, Fase 9).
 * Os limites (0 e 1.000 aceitos, imediatamente fora rejeitados) e a escala ficam em
 * {@code WaterBalanceValueObjectsTest}; aqui ficam o texto "irrigação manual ..." e o agregado.
 *
 * <p><strong>Validates: Requirements 2.13, 2.14, 3.8, 3.10</strong>
 */
class ManualIrrigationTest {

    private static final UUID ID = UUID.randomUUID();
    private static final UUID AREA = UUID.randomUUID();
    private static final LocalDate DAY = LocalDate.of(2026, 4, 19);

    @Test
    void depthAcceptsZeroAndTheUpperLimit() {
        assertThat(new ManualIrrigationDepth(BigDecimal.ZERO).value()).isEqualByComparingTo("0");
        assertThat(new ManualIrrigationDepth(new BigDecimal("1000")).value()).isEqualByComparingTo("1000");
    }

    @Test
    void depthRejectionsUseTheManualIrrigationWording() {
        assertThatThrownBy(() -> new ManualIrrigationDepth(null))
                .isInstanceOf(NullPointerException.class).hasMessage("irrigação manual não pode ser nula");
        assertThatThrownBy(() -> new ManualIrrigationDepth(new BigDecimal("-0.01")))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("irrigação manual não pode ser negativa");
        assertThatThrownBy(() -> new ManualIrrigationDepth(new BigDecimal("1000.01")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("irrigação manual deve ser no máximo 1.000 mm");
        assertThatThrownBy(() -> new ManualIrrigationDepth(new BigDecimal("1.234")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("irrigação manual deve ter no máximo 2 casas decimais");
    }

    @Test
    void aggregateKeepsItsFieldsAndZeroIsAValidValue() {
        ManualIrrigation zero = new ManualIrrigation(ID, AREA, DAY, new ManualIrrigationDepth(BigDecimal.ZERO));

        assertThat(zero.getId()).isEqualTo(ID);
        assertThat(zero.getAreaId()).isEqualTo(AREA);
        assertThat(zero.getDate()).isEqualTo(DAY);
        assertThat(zero.getDepth().value()).isEqualByComparingTo("0");
    }

    @Test
    void aggregateRejectsNullFields() {
        ManualIrrigationDepth depth = new ManualIrrigationDepth(BigDecimal.ONE);

        assertThatThrownBy(() -> new ManualIrrigation(null, AREA, DAY, depth)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ManualIrrigation(ID, null, DAY, depth)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ManualIrrigation(ID, AREA, null, depth)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ManualIrrigation(ID, AREA, DAY, null))
                .isInstanceOf(NullPointerException.class).hasMessage("irrigação manual não pode ser nula");
    }
}
