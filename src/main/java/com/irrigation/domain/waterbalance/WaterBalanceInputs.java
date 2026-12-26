package com.irrigation.domain.waterbalance;

import com.irrigation.domain.model.valueobjects.ManualIrrigationDepth;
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
 * <p>Combinações válidas de {@code firstDayOfPlan} e {@code previousAfdFinal}:
 * no primeiro dia de qualquer plano, {@code previousAfdFinal} deve ser nulo; nos demais dias,
 * deve estar presente. Qualquer outra combinação lança {@link IllegalArgumentException}.
 * O DH (resultado) não é entrada: é calculado a partir das entradas do dia, do contexto e de AFDf.
 *
 * <p>A IM não entra no balanço diretamente: entra via LA (Lâmina Aplicada). O LA do dia
 * ({@code IM + DH} quando recomendado) é calculado como resultado; o LA do dia anterior, já
 * persistido, é a entrada {@code previousDayAppliedDepth}, zero no {@code cycleDay = 1} de
 * qualquer plano.
 *
 * @param etp                ETP do dia (mm)
 * @param precipitation      P, precipitação do dia (mm)
 * @param manualIrrigation  IM, irrigação manual aplicada no dia (mm); usada apenas para compor o LA
 * @param fieldCapacity      CC gravimétrica (%)
 * @param permanentWiltingPoint PMP gravimétrico (%)
 * @param bulkDensity        D, densidade do solo
 * @param rootDepth          Z, profundidade radicular (mm)
 * @param kc                 KC, coeficiente de cultura
 * @param availabilityFactor F, fator de disponibilidade (0 a 1, decimal; nunca percentual)
 * @param sprinklerRate      taxa de aplicação do aspersor (mm/h); nula só em plano de pivô central, cujo tempo
 *                           de funcionamento vem da tabela do pivô
 * @param firstDayOfPlan indica o primeiro dia (data de início) do plano de manejo do dia; cada plano é uma cadeia independente
 * @param previousAfdFinal   AFDf do dia anterior; nulo no primeiro dia do plano
 * @param previousDayAppliedDepth LA persistido do dia anterior no mesmo plano (mm); obrigatoriamente
 *                           zero quando {@code cycleDay = 1}
 * @param cycleContext       dia do plano e TR; nulo somente em balanço legado
 *                           (gravado antes da V7), que nunca é recalculado
 *
 * (Req 7.9, 7.10, 15.1)
 */
public record WaterBalanceInputs(
        EtpDepth etp,
        PrecipitationDepth precipitation,
        ManualIrrigationDepth manualIrrigation,
        GravimetricWaterContent fieldCapacity,
        GravimetricWaterContent permanentWiltingPoint,
        BulkDensity bulkDensity,
        RootDepth rootDepth,
        Kc kc,
        AvailabilityFactor availabilityFactor,
        SprinklerRate sprinklerRate,
        boolean firstDayOfPlan,
        BigDecimal previousAfdFinal,
        BigDecimal previousDayAppliedDepth,
        CycleContext cycleContext) {

    public WaterBalanceInputs {
        Objects.requireNonNull(etp, "ETP não pode ser nula");
        Objects.requireNonNull(precipitation, "P não pode ser nula");
        Objects.requireNonNull(manualIrrigation, "IM não pode ser nula");
        Objects.requireNonNull(fieldCapacity, "CC não pode ser nula");
        Objects.requireNonNull(permanentWiltingPoint, "PMP não pode ser nulo");
        Objects.requireNonNull(bulkDensity, "D não pode ser nula");
        Objects.requireNonNull(rootDepth, "Z não pode ser nula");
        Objects.requireNonNull(kc, "KC não pode ser nulo");
        Objects.requireNonNull(availabilityFactor, "F não pode ser nulo");
        Objects.requireNonNull(previousDayAppliedDepth, "O LA do dia anterior é obrigatório (0 se cycleDay = 1)");
        if (previousDayAppliedDepth.signum() < 0) {
            throw new IllegalArgumentException("O LA do dia anterior não pode ser negativo");
        }
        if (firstDayOfPlan && previousAfdFinal != null) {
            throw new IllegalArgumentException(
                    "No primeiro dia do plano a AFDf anterior deve ser nula");
        }
        if (!firstDayOfPlan && previousAfdFinal == null) {
            throw new IllegalArgumentException(
                    "Nos dias seguintes ao primeiro a AFDf anterior é obrigatória");
        }
        if (firstDayOfPlan && cycleContext != null && cycleContext.cycleDay().value() != 1) {
            throw new IllegalArgumentException(
                    "O primeiro dia do plano deve ter cycleDay = 1");
        }
        if (cycleContext != null && cycleContext.cycleDay().value() == 1
                && previousDayAppliedDepth.signum() != 0) {
            throw new IllegalArgumentException(
                    "No cycleDay = 1 de qualquer plano o LA do dia anterior é zero");
        }
    }

    /**
     * Construtor de compatibilidade sem o LA do dia anterior (assume zero), usado enquanto os
     * pontos de chamada legados são migrados para o carregamento do LA persistido.
     */
    public WaterBalanceInputs(EtpDepth etp, PrecipitationDepth precipitation,
                              ManualIrrigationDepth manualIrrigation,
                              GravimetricWaterContent fieldCapacity,
                              GravimetricWaterContent permanentWiltingPoint,
                              BulkDensity bulkDensity, RootDepth rootDepth, Kc kc,
                              AvailabilityFactor availabilityFactor, SprinklerRate sprinklerRate,
                              boolean firstDayOfPlan, BigDecimal previousAfdFinal,
                              CycleContext cycleContext) {
        this(etp, precipitation, manualIrrigation, fieldCapacity, permanentWiltingPoint,
                bulkDensity, rootDepth, kc, availabilityFactor, sprinklerRate,
                firstDayOfPlan, previousAfdFinal, BigDecimal.ZERO, cycleContext);
    }
}
