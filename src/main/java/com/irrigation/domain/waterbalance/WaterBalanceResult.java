package com.irrigation.domain.waterbalance;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Resultado do balanço hídrico de um dia, sem arredondamento de ETc, CAD, AFDi, AFDf, DH e LA.
 *
 * @param etc                   ETc, evapotranspiração da cultura (mm)
 * @param cad                   CAD, capacidade de água disponível (mm)
 * @param afdInitial            AFDi, água facilmente disponível no início do dia (mm)
 * @param afdFinal              AFDf, água facilmente disponível no fim do dia (mm), limitada por
 *                              AFDi no cycleDay = 1 e por CAD × F nos demais dias
 * @param waterDeficit          DH, déficit hídrico (mm), com sinal; ver as fórmulas em {@link WaterBalanceCalculator}
 * @param appliedDepth          LA, Lâmina Aplicada do dia (mm): IM + DH quando recomendado; zero
 *                              quando não há recomendação. Imutável no reprocessamento
 * @param recommended           indica se há recomendação de irrigação
 * @param noRecommendationReason motivo da ausência de recomendação; nulo quando não se aplica
 * @param operatingTimeHours    tempo de funcionamento em horas (escala 10); zero se não recomendado
 *
 * (Req 7.9, 7.10, 15.1)
 */
public record WaterBalanceResult(
        BigDecimal etc,
        BigDecimal cad,
        BigDecimal afdInitial,
        BigDecimal afdFinal,
        BigDecimal waterDeficit,
        BigDecimal appliedDepth,
        boolean recommended,
        NoRecommendationReason noRecommendationReason,
        BigDecimal operatingTimeHours) {

    public WaterBalanceResult {
        Objects.requireNonNull(etc, "ETc não pode ser nula");
        Objects.requireNonNull(cad, "CAD não pode ser nula");
        Objects.requireNonNull(afdInitial, "AFDi não pode ser nula");
        Objects.requireNonNull(afdFinal, "AFDf não pode ser nula");
        Objects.requireNonNull(waterDeficit, "DH não pode ser nulo");
        Objects.requireNonNull(appliedDepth, "LA não pode ser nulo");
        Objects.requireNonNull(operatingTimeHours, "Tempo de funcionamento não pode ser nulo");
        if (appliedDepth.signum() < 0) {
            throw new IllegalArgumentException("LA não pode ser negativo");
        }
    }

    /**
     * Construtor de compatibilidade sem o LA (assume zero, coerente com a ausência de recomendação),
     * usado enquanto os pontos de chamada legados são migrados.
     */
    public WaterBalanceResult(BigDecimal etc, BigDecimal cad, BigDecimal afdInitial, BigDecimal afdFinal,
                              BigDecimal waterDeficit, boolean recommended,
                              NoRecommendationReason noRecommendationReason,
                              BigDecimal operatingTimeHours) {
        this(etc, cad, afdInitial, afdFinal, waterDeficit, BigDecimal.ZERO,
                recommended, noRecommendationReason, operatingTimeHours);
    }

    /**
     * Cópia com o LA substituído. Usado no reprocessamento para preservar o LA gravado na revisão
     * anterior (o fato da irrigação é imutável) quando o restante do balanço é recalculado.
     */
    public WaterBalanceResult withAppliedDepth(BigDecimal appliedDepth) {
        return new WaterBalanceResult(etc, cad, afdInitial, afdFinal, waterDeficit,
                appliedDepth, recommended, noRecommendationReason, operatingTimeHours);
    }
}
