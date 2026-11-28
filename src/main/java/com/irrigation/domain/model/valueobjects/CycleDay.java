package com.irrigation.domain.model.valueobjects;

/**
 * Value object representando o dia do ciclo: o dia do plano de manejo, contado a partir de 1 na data
 * de início do plano (data − início do plano + 1). É derivado do plano, não informado pelo cliente.
 * Maior ou igual a 1, sem limite superior. O limite inferior fica na constante {@link #MIN}.
 * O intervalo mínimo de rega (TR) é representado por {@link MinIrrigationInterval}.
 */
public record CycleDay(int value) {

    public static final int MIN = 1;

    public CycleDay {
        if (value < MIN) {
            throw new IllegalArgumentException("dia do ciclo deve ser maior ou igual a " + MIN);
        }
    }
}
