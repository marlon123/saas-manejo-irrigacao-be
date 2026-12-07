package com.irrigation.domain.waterbalance;

import com.irrigation.domain.model.valueobjects.CycleDay;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;

import java.util.Objects;

/**
 * Contexto do ciclo de um dia do balanço, derivado do plano de manejo (nunca informado pelo
 * cliente).
 *
 * <p>A recomendação usa apenas o TR do plano e o DH do dia: o mecanismo de referência de
 * intervalo e os "dias desde a referência" foram removidos (spec
 * afd-final-irrigation-recommendation-correction, Req 8).
 *
 * @param cycleDay              dia do plano de manejo (data − início do plano + 1); o
 *                              {@code cycleDay = 1} de qualquer plano é o primeiro dia do turno
 * @param minIrrigationInterval TR do plano usado no cálculo
 */
public record CycleContext(CycleDay cycleDay, MinIrrigationInterval minIrrigationInterval) {

    public CycleContext {
        Objects.requireNonNull(cycleDay, "cycleDay não pode ser nulo");
        Objects.requireNonNull(minIrrigationInterval, "minIrrigationInterval não pode ser nulo");
    }

    /**
     * Construtor de compatibilidade com o terceiro componente ({@code daysSinceReference}),
     * removido; o valor é ignorado. Existe enquanto os pontos de chamada legados são migrados.
     */
    public CycleContext(CycleDay cycleDay, MinIrrigationInterval minIrrigationInterval,
                        int ignoredDaysSinceReference) {
        this(cycleDay, minIrrigationInterval);
    }
}
