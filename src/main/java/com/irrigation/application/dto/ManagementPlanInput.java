package com.irrigation.application.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Dados de entrada para criar ou atualizar um plano de manejo (Req 4.1 a 4.5 do módulo de balanço hídrico).
 *
 * <p>Os tipos são brutos e anuláveis para que o serviço acumule todas as violações em uma só resposta 400
 * (Req 4.5). {@code fFactor} é o fator de disponibilidade F (adimensional, entre 0 exclusive e 1, nunca
 * dividido por 100). {@code sprinklerRateMmPerHour} é a taxa do aspersor, em mm/h. {@code minIrrigationIntervalDays} é o
 * intervalo mínimo de rega (TR), inteiro de 1 a 10 dias (obrigatório; um decimal como {@code 4.0} é aceito).
 * {@code irrigationSystem} é o sistema de irrigação do plano: texto obrigatório e exato, {@code SPRINKLER} ou
 * {@code CENTER_PIVOT}, sem valor padrão (nulo ou outro valor gera 400). {@code endDate} e {@code active} são obrigatórios (sem valor padrão; ausentes geram 400).
 *
 * <p>Um mesmo input serve para criar e atualizar. Na atualização, só {@code fFactor},
 * {@code sprinklerRateMmPerHour}, {@code minIrrigationIntervalDays}, {@code irrigationSystem} e {@code endDate} mudam
 * (o sistema pode ser trocado a qualquer momento, mesmo com balanços gravados); trocar cultura ou solo com balanço
 * existente é recusado pelo serviço (Req 4.10).
 */
public record ManagementPlanInput(
        UUID cropId,
        UUID soilProfileId,
        LocalDate startDate,
        LocalDate endDate,
        BigDecimal fFactor,
        BigDecimal sprinklerRateMmPerHour,
        BigDecimal minIrrigationIntervalDays,
        String irrigationSystem,
        Boolean active) {
}
