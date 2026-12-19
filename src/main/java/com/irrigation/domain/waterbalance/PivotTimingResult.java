package com.irrigation.domain.waterbalance;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Resultado da seleção do tempo de volta do pivô central.
 *
 * <p>Se o status é {@link PivotTimingStatus#REIRRIGATION_REQUIRED}, a configuração deve ser a
 * máxima da tabela padrão; quem constrói o resultado garante isso.
 *
 * @param status        situação da seleção
 * @param configuration configuração selecionada
 */
public record PivotTimingResult(PivotTimingStatus status, PivotConfiguration configuration) {

    public PivotTimingResult {
        Objects.requireNonNull(status, "status não pode ser nulo");
        Objects.requireNonNull(configuration, "configuration não pode ser nula");
    }

    public int speedPercent() {
        return configuration.speedPercent();
    }

    public BigDecimal depthMm() {
        return configuration.depthMm();
    }

    public BigDecimal lapTimeHours() {
        return configuration.lapTimeHours();
    }
}
