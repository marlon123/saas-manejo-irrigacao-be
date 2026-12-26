package com.irrigation.presentation.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Representação de um plano de manejo. {@code active} define se o plano está ativo. */
@Schema(description = "Plano de manejo de uma área")
public record ManagementPlanResponse(
        @Schema(description = "Identificador do plano") UUID id,
        @Schema(description = "Identificador da área") UUID areaId,
        @Schema(description = "Identificador da cultura") UUID cropId,
        @Schema(description = "Identificador do perfil de solo") UUID soilProfileId,
        @Schema(description = "Data de início do plano", example = "2026-03-01") LocalDate startDate,
        @Schema(description = "Data de término do plano", example = "2026-08-31") LocalDate endDate,
        @Schema(description = "Flag de plano ativo. A área tem no máximo um plano ativo", example = "true")
        boolean active,
        @Schema(description = "Fator de disponibilidade F (adimensional, de 0 exclusive a 1)", example = "0.50")
        BigDecimal fFactor,
        @Schema(description = "Taxa do aspersor em mm/h; pode ser nula em plano de pivô central", example = "5.00",
                nullable = true) BigDecimal sprinklerRateMmPerHour,
        @Schema(description = "Intervalo mínimo de rega (TR) em dias, inteiro de 1 a 10", example = "4",
                minimum = "1", maximum = "10")
        int minIrrigationIntervalDays,
        @Schema(description = "Sistema de irrigação do plano. No aspersor o tempo de irrigação é DH ÷ taxa do "
                + "aspersor; no pivô central vem da tabela do pivô",
                example = "SPRINKLER")
        com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem irrigationSystem) {
}