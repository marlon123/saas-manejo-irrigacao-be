package com.irrigation.presentation.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;

/**
 * Corpo de requisição do cálculo do balanço hídrico diário (Req 7). Sem anotações de obrigatoriedade: o
 * serviço valida e acumula as violações em {@code violations[]}.
 *
 * <p>O {@code cycleDay} é derivado do plano e fica oculto no OpenAPI: o componente existe só para o serviço
 * detectar o envio e responder 400 com violação em {@code cycleDay} (PA-04, DD-05).
 */
@Schema(description = "Dados para calcular o balanço hídrico diário da área")
public record CalculateWaterBalanceRequest(
        @Schema(description = "Data do balanço (obrigatória), formato AAAA-MM-DD. O dia do ciclo (cycleDay) é derivado do plano de manejo (data − início do plano + 1) e não deve ser enviado: enviá-lo gera 400.", example = "2026-04-10")
        LocalDate date,
        @Schema(hidden = true)
        Object cycleDay) {
}