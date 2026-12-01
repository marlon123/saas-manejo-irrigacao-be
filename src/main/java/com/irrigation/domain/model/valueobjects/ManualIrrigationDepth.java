package com.irrigation.domain.model.valueobjects;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Value object representando a Irrigação Manual (IM) aplicada no dia, em mm.
 * (Req 6.3 — de 0 a 1.000 mm inclusive, até 2 casas decimais; zero é válido)
 */
public record ManualIrrigationDepth(BigDecimal value) {

    private static final BigDecimal MIN = BigDecimal.ZERO;
    private static final BigDecimal MAX = new BigDecimal("1000");
    private static final int MAX_SCALE = 2;

    public ManualIrrigationDepth {
        Objects.requireNonNull(value, "irrigação manual não pode ser nula");
        if (value.compareTo(MIN) < 0) {
            throw new IllegalArgumentException("irrigação manual não pode ser negativa");
        }
        if (value.compareTo(MAX) > 0) {
            throw new IllegalArgumentException("irrigação manual deve ser no máximo 1.000 mm");
        }
        if (DecimalPlaces.exceeds(value, MAX_SCALE)) {
            throw new IllegalArgumentException("irrigação manual deve ter no máximo 2 casas decimais");
        }
    }
}
