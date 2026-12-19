package com.irrigation.domain.waterbalance;

import com.irrigation.domain.model.valueobjects.DecimalPlaces;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * Configuração do pivô central: velocidade do percentímetro, lâmina aplicada e tempo de volta.
 * Os valores não são normalizados nem arredondados.
 *
 * @param speedPercent  velocidade em porcentagem (positiva)
 * @param depthMm       lâmina em mm (positiva, no máximo 1 casa decimal)
 * @param lapTimeHours  tempo de volta em horas (positivo)
 */
public record PivotConfiguration(int speedPercent, BigDecimal depthMm, BigDecimal lapTimeHours) {

    public PivotConfiguration {
        Objects.requireNonNull(depthMm, "depthMm não pode ser nulo");
        Objects.requireNonNull(lapTimeHours, "lapTimeHours não pode ser nulo");
        if (speedPercent <= 0) {
            throw new IllegalArgumentException("speedPercent deve ser positivo: " + speedPercent);
        }
        if (depthMm.signum() <= 0) {
            throw new IllegalArgumentException("depthMm deve ser positivo: " + depthMm);
        }
        if (DecimalPlaces.exceeds(depthMm, 1)) {
            throw new IllegalArgumentException(
                    "depthMm deve ter no máximo 1 casa decimal: " + depthMm);
        }
        if (lapTimeHours.signum() <= 0) {
            throw new IllegalArgumentException("lapTimeHours deve ser positivo: " + lapTimeHours);
        }
    }
}
