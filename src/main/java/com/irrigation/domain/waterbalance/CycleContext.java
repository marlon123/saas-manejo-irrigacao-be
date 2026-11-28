package com.irrigation.domain.waterbalance;

import com.irrigation.domain.model.valueobjects.CycleDay;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;

import java.util.Objects;

/**
 * Contexto do ciclo de um dia do balanço, derivado do plano de manejo e do histórico (nunca informado
 * pelo cliente).
 *
 * <p>Invariantes: nenhum componente é nulo e {@code 0 <= daysSinceReference <= cycleDay − 1}. A
 * referência do intervalo é o último dia recomendado do mesmo plano ou, se não houver, o primeiro dia do
 * plano, então a distância até ela nunca passa de {@code cycleDay − 1}.
 *
 * @param cycleDay             dia do plano de manejo (data − início do plano + 1)
 * @param minIrrigationInterval TR do plano usado no cálculo
 * @param daysSinceReference   dias entre a data e a referência do intervalo
 */
public record CycleContext(CycleDay cycleDay, MinIrrigationInterval minIrrigationInterval, int daysSinceReference) {

    public CycleContext {
        Objects.requireNonNull(cycleDay, "cycleDay não pode ser nulo");
        Objects.requireNonNull(minIrrigationInterval, "minIrrigationInterval não pode ser nulo");
        if (daysSinceReference < 0 || daysSinceReference > cycleDay.value() - 1) {
            throw new IllegalArgumentException(
                    "daysSinceReference deve estar entre 0 e cycleDay − 1 (" + (cycleDay.value() - 1) + ")");
        }
    }
}
