package com.irrigation.domain.waterbalance;

import com.irrigation.domain.model.valueobjects.AppliedIrrigationDepth;
import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.BulkDensity;
import com.irrigation.domain.model.valueobjects.EtpDepth;
import com.irrigation.domain.model.valueobjects.GravimetricWaterContent;
import com.irrigation.domain.model.valueobjects.Kc;
import com.irrigation.domain.model.valueobjects.PrecipitationDepth;
import com.irrigation.domain.model.valueobjects.RootDepth;
import com.irrigation.domain.model.valueobjects.SprinklerRate;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Entradas do calculador do balanço hídrico de um dia.
 *
 * <p>Combinações válidas de {@code firstDayOfFirstPlan} e {@code previousAfdFinal}:
 * no primeiro dia do primeiro plano, {@code previousAfdFinal} deve ser nulo; nos demais dias,
 * deve estar presente. Qualquer outra combinação lança {@link IllegalArgumentException}.
 * O DH (resultado) não é entrada: é calculado a partir das entradas do dia, do contexto e de AFDf.
 *
 * @param etp                ETP do dia (mm)
 * @param precipitation      P, precipitação do dia (mm)
 * @param appliedIrrigation  IR, irrigação real aplicada no dia (mm)
 * @param fieldCapacity      CC gravimétrica (%)
 * @param permanentWiltingPoint PMP gravimétrico (%)
 * @param bulkDensity        D, densidade do solo
 * @param rootDepth          Z, profundidade radicular (mm)
 * @param kc                 KC, coeficiente de cultura
 * @param availabilityFactor F, fator de disponibilidade (0 a 1)
 * @param sprinklerRate      taxa de aplicação do aspersor (mm/h)
 * @param firstDayOfFirstPlan indica o primeiro dia do primeiro plano de manejo da área
 * @param previousAfdFinal   AFDf do dia anterior; nulo no primeiro dia do primeiro plano
 * @param cycleContext       dia do plano, TR e dias desde a referência; nulo somente em balanço legado
 *                           (gravado antes da V7), que nunca é recalculado
 *
 * (Req 7.9, 7.10, 15.1)
 */
public record WaterBalanceInputs(
        EtpDepth etp,
        PrecipitationDepth precipitation,
        AppliedIrrigationDepth appliedIrrigation,
        GravimetricWaterContent fieldCapacity,
        GravimetricWaterContent permanentWiltingPoint,
        BulkDensity bulkDensity,
        RootDepth rootDepth,
        Kc kc,
        AvailabilityFactor availabilityFactor,
        SprinklerRate sprinklerRate,
        boolean firstDayOfFirstPlan,
        BigDecimal previousAfdFinal,
        CycleContext cycleContext) {

    public WaterBalanceInputs {
        Objects.requireNonNull(etp, "ETP não pode ser nula");
        Objects.requireNonNull(precipitation, "P não pode ser nula");
        Objects.requireNonNull(appliedIrrigation, "IR não pode ser nula");
        Objects.requireNonNull(fieldCapacity, "CC não pode ser nula");
        Objects.requireNonNull(permanentWiltingPoint, "PMP não pode ser nulo");
        Objects.requireNonNull(bulkDensity, "D não pode ser nula");
        Objects.requireNonNull(rootDepth, "Z não pode ser nula");
        Objects.requireNonNull(kc, "KC não pode ser nulo");
        Objects.requireNonNull(availabilityFactor, "F não pode ser nulo");
        Objects.requireNonNull(sprinklerRate, "Sprinkler_Rate não pode ser nula");
        if (firstDayOfFirstPlan && previousAfdFinal != null) {
            throw new IllegalArgumentException(
                    "No primeiro dia do primeiro plano a AFDf anterior deve ser nula");
        }
        if (!firstDayOfFirstPlan && previousAfdFinal == null) {
            throw new IllegalArgumentException(
                    "Nos dias seguintes ao primeiro a AFDf anterior é obrigatória");
        }
        if (firstDayOfFirstPlan && cycleContext != null && cycleContext.cycleDay().value() != 1) {
            throw new IllegalArgumentException(
                    "O primeiro dia do primeiro plano deve ter cycleDay = 1");
        }
    }
}
