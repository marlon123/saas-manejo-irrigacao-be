package com.irrigation.domain.model.valueobjects;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Value object representando o intervalo mínimo de rega (TR) do plano de manejo, em dias.
 * (Inteiro de 1 a 10.)
 */
public record MinIrrigationInterval(int value) {

    public static final int MIN = 1;
    public static final int MAX = 10;

    private static final BigDecimal MIN_DECIMAL = BigDecimal.valueOf(MIN);
    private static final BigDecimal MAX_DECIMAL = BigDecimal.valueOf(MAX);

    public MinIrrigationInterval {
        if (value < MIN || value > MAX) {
            throw new IllegalArgumentException(
                    "intervalo mínimo de rega (TR) deve ser um inteiro de " + MIN + " a " + MAX + " dias");
        }
    }

    /**
     * Converte um decimal bruto em TR. Compara com os limites antes de converter (evita
     * {@link ArithmeticException} em valores enormes), rejeita parte fracionária diferente de zero e
     * aceita {@code 4.0}.
     *
     * @throws IllegalArgumentException se o valor for nulo, fora da faixa ou não inteiro
     */
    public static MinIrrigationInterval fromDecimal(BigDecimal raw) {
        Objects.requireNonNull(raw, "intervalo mínimo de rega (TR) não pode ser nulo");
        if (raw.compareTo(MIN_DECIMAL) < 0 || raw.compareTo(MAX_DECIMAL) > 0) {
            throw new IllegalArgumentException(
                    "intervalo mínimo de rega (TR) deve ser um inteiro de " + MIN + " a " + MAX + " dias");
        }
        if (raw.stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException("intervalo mínimo de rega (TR) deve ser um número inteiro de dias");
        }
        return new MinIrrigationInterval(raw.intValueExact());
    }
}
