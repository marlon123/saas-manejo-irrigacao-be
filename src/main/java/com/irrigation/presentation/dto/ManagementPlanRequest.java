package com.irrigation.presentation.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Corpo de requisição para criar ou atualizar um plano de manejo (Req 4 do módulo de balanço hídrico).
 *
 * <p>Sem anotações de obrigatoriedade ou faixa: o serviço valida e devolve todas as violações juntas em
 * {@code violations[]}. Na atualização, só {@code fFactor}, {@code sprinklerRateMmPerHour},
 * {@code minIrrigationIntervalDays}, {@code irrigationSystem}, {@code endDate} e {@code active} mudam.
 *
 * <p>{@code irrigationSystem} é obrigatório e recebido como texto ({@code SPRINKLER} ou {@code CENTER_PIVOT}),
 * sem Bean Validation: o serviço rejeita ausente ou inválido em {@code violations[]}. No aspersor, o tempo de
 * irrigação é DH ÷ taxa; no pivô central, vem da tabela do pivô.
 */
@Schema(description = "Dados para criar ou atualizar um plano de manejo da área")
public record ManagementPlanRequest(
        @Schema(description = "Identificador da cultura (obrigatório)")
        UUID cropId,
        @Schema(description = "Identificador do perfil de solo (obrigatório)")
        UUID soilProfileId,
        @Schema(description = "Data de início do plano (obrigatória), formato AAAA-MM-DD", example = "2026-03-01")
        LocalDate startDate,
        @Schema(description = "Data de término do plano (obrigatória), formato AAAA-MM-DD, não anterior ao início",
                requiredMode = Schema.RequiredMode.REQUIRED,
                example = "2026-08-31")
        LocalDate endDate,
        @Schema(description = "Fator de disponibilidade F, adimensional, maior que 0 e até 1 (nunca em porcentagem)",
                example = "0.50")
        BigDecimal fFactor,
        @Schema(description = "Taxa do aspersor em mm/h, maior que 0. Obrigatória no aspersor (SPRINKLER); opcional "
                + "no pivô central (CENTER_PIVOT), cujo tempo vem da tabela do pivô", example = "5.00", nullable = true)
        BigDecimal sprinklerRateMmPerHour,
        @Schema(description = "Intervalo mínimo de rega (TR) em dias, inteiro de 1 a 10 (obrigatório)",
                example = "4", minimum = "1", maximum = "10")
        BigDecimal minIrrigationIntervalDays,
        @Schema(description = "Sistema de irrigação do plano (obrigatório). No aspersor (SPRINKLER) o tempo de "
                + "irrigação é DH ÷ taxa do aspersor; no pivô central (CENTER_PIVOT) vem da tabela do pivô",
                requiredMode = Schema.RequiredMode.REQUIRED,
                allowableValues = {"SPRINKLER", "CENTER_PIVOT"}, example = "SPRINKLER")
        String irrigationSystem,
        @Schema(description = "Flag de plano ativo (obrigatória). Só ela define se o plano está ativo; a área "
                + "aceita no máximo um plano ativo (422 se já houver outro)",
                requiredMode = Schema.RequiredMode.REQUIRED, example = "true")
        Boolean active) {
}