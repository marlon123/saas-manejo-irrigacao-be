package com.irrigation.presentation.dto;

import com.irrigation.domain.model.enums.IrrigationSystemType;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Representação de uma área retornada pela API.
 */
public record AreaResponse(
        UUID id,
        String name,
        BigDecimal areaHectares,
        BigDecimal latitude,
        BigDecimal longitude,
        String generalCharacteristics,
        @Schema(deprecated = true, nullable = true, description = "Obsoleto. Não é usado em nenhum cálculo. "
                + "Informe o sistema de irrigação no plano de manejo (campo irrigationSystem)")
        IrrigationSystemType irrigationSystemType,
        BigDecimal systemFlowRate,
        BigDecimal irrigationEfficiency) {
}
