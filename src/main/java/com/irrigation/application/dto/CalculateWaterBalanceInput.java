package com.irrigation.application.dto;

import java.time.LocalDate;

/**
 * Entrada do cálculo do balanço hídrico diário de uma área (Req 7.1).
 *
 * <p>Os campos são nulos quando ausentes na requisição; a validação (data obrigatória) fica no serviço,
 * que acumula todas as violações.
 *
 * <p>O {@code cycleDay} é derivado do plano de manejo e não deve ser informado. O componente existe só para
 * detectar o envio: qualquer valor não nulo gera a violação {@code cycleDay} (PA-04, DD-05). É do tipo
 * {@link Object} para que um valor de qualquer formato (número, texto) seja recusado do mesmo modo.
 *
 * @param date     data do balanço (dia civil)
 * @param cycleDay valor enviado pelo cliente, recusado quando não nulo
 */
public record CalculateWaterBalanceInput(LocalDate date, Object cycleDay) {
}
