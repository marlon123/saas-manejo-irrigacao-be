package com.irrigation.application.dto;

import com.irrigation.application.waterbalance.PresentationRounding;
import com.irrigation.application.waterbalance.PresentationRounding.OperatingTimeView;
import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem;
import com.irrigation.domain.waterbalance.PivotTimingResult;
import com.irrigation.domain.waterbalance.WaterBalanceInputs;
import com.irrigation.domain.waterbalance.WaterBalanceResult;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Saída de um balanço hídrico diário, em três grupos: {@code inputs}, {@code results} e {@code control}.
 *
 * <p>O arredondamento de apresentação (Requisitos 15.4 a 15.7) é aplicado só na montagem deste DTO, por
 * {@link PresentationRounding}. O valor persistido nunca é alterado. {@code waterDeficitMm} (DH, resultado) e
 * {@code manualIrrigationMm} (IM, entrada) são campos distintos (Requisito 9.5).
 *
 * @param id               identificador do registro
 * @param areaId           área
 * @param date             data do balanço
 * @param cycleDay         dia do plano de manejo, derivado; nulo em balanço legado
 * @param managementPlanId plano de manejo usado
 * @param cropId           cultura usada
 * @param soilProfileId    perfil de solo usado
 * @param inputs           snapshot das entradas
 * @param results          resultados do cálculo
 * @param control          dados de controle da revisão
 */
public record WaterBalanceOutput(
        UUID id,
        UUID areaId,
        LocalDate date,
        Integer cycleDay,
        UUID managementPlanId,
        UUID cropId,
        UUID soilProfileId,
        WaterBalanceInputsOutput inputs,
        WaterBalanceResultsOutput results,
        WaterBalanceControlOutput control) {

    /** Entradas do cálculo. Valores em mm com 2 casas; os demais como armazenados. */
    public record WaterBalanceInputsOutput(
            BigDecimal etpMm,
            BigDecimal precipitationMm,
            BigDecimal manualIrrigationMm,
            BigDecimal fieldCapacityPct,
            BigDecimal wiltingPointPct,
            BigDecimal bulkDensityGCm3,
            BigDecimal rootDepthMm,
            BigDecimal kc,
            BigDecimal fFactor,
            BigDecimal sprinklerRateMmPerHour,
            Integer minIrrigationIntervalDays,
            Integer daysSinceReference,
            String irrigationSystem) {

        static WaterBalanceInputsOutput from(WaterBalanceInputs in, ManagementPlanIrrigationSystem system) {
            // TR vem do contexto do ciclo; nulo em balanço legado.
            var context = in.cycleContext();
            return new WaterBalanceInputsOutput(
                    PresentationRounding.roundMm(in.etp().value()),
                    PresentationRounding.roundMm(in.precipitation().value()),
                    PresentationRounding.roundMm(in.manualIrrigation().value()),
                    in.fieldCapacity().value(),
                    in.permanentWiltingPoint().value(),
                    in.bulkDensity().value(),
                    PresentationRounding.roundMm(in.rootDepth().value()),
                    in.kc().value(),
                    in.availabilityFactor().value(),
                    in.sprinklerRate() == null ? null : in.sprinklerRate().value(),
                    context == null ? null : context.minIrrigationInterval().value(),
                    // Conceito removido (spec afd-final, Req 8): sempre nulo em balanços novos;
                    // mantido no contrato para leitura de dados legados persistidos.
                    null,
                    // Instantâneo do plano no cálculo; nulo em balanços anteriores (Req 12.9).
                    system == null ? null : system.name());
        }
    }

    /** Tempo de funcionamento: horas com 4 casas e a distribuição em horas inteiras e minutos. */
    public record OperatingTimeOutput(BigDecimal hours, int wholeHours, int minutes) {

        static OperatingTimeOutput from(BigDecimal persistedHours) {
            OperatingTimeView view = PresentationRounding.operatingTime(persistedHours);
            return new OperatingTimeOutput(view.hours(), view.wholeHours(), view.minutes());
        }
    }

    /** Resultados do cálculo. Valores em mm com 2 casas, {@code HALF_UP}. */
    public record WaterBalanceResultsOutput(
            BigDecimal etcMm,
            BigDecimal cadMm,
            BigDecimal afdInitialMm,
            BigDecimal afdFinalMm,
            BigDecimal waterDeficitMm,
            BigDecimal appliedDepthMm,
            boolean irrigationRecommended,
            String noRecommendationReason,
            OperatingTimeOutput operatingTime,
            PivotTimingOutput pivotTiming) {

        static WaterBalanceResultsOutput from(WaterBalanceResult r) {
            return new WaterBalanceResultsOutput(
                    PresentationRounding.roundMm(r.etc()),
                    PresentationRounding.roundMm(r.cad()),
                    PresentationRounding.roundMm(r.afdInitial()),
                    PresentationRounding.roundMm(r.afdFinal()),
                    PresentationRounding.roundMm(r.waterDeficit()),
                    PresentationRounding.roundMm(r.appliedDepth()),
                    r.recommended(),
                    r.noRecommendationReason() == null ? null : r.noRecommendationReason().name(),
                    OperatingTimeOutput.from(r.operatingTimeHours()),
                    PivotTimingOutput.from(r.pivotTiming()));
        }
    }

    /**
     * Tempo de volta do pivô central. {@code depthMm} e {@code lapTimeHours} saem como na tabela, sem
     * arredondamento de apresentação (Req 7.4).
     */
    public record PivotTimingOutput(String status, int speedPercent, BigDecimal depthMm, BigDecimal lapTimeHours) {

        static PivotTimingOutput from(PivotTimingResult timing) {
            if (timing == null) {
                return null;
            }
            return new PivotTimingOutput(timing.status().name(), timing.speedPercent(), timing.depthMm(),
                    timing.lapTimeHours());
        }
    }

    /** Dados de controle: metodologia, instante do cálculo, revisão e indicador de corrente. */
    public record WaterBalanceControlOutput(
            Instant calculatedAt,
            String methodologyId,
            String methodologyVersion,
            int revision,
            boolean current) {
    }

    /** Monta a saída a partir do agregado, arredondando só a apresentação. */
    public static WaterBalanceOutput from(DailyWaterBalance balance) {
        return new WaterBalanceOutput(
                balance.id(),
                balance.areaId(),
                balance.date(),
                balance.inputs().cycleContext() == null ? null : balance.inputs().cycleContext().cycleDay().value(),
                balance.managementPlanId(),
                balance.cropId(),
                balance.soilProfileId(),
                WaterBalanceInputsOutput.from(balance.inputs(), balance.result().irrigationSystem()),
                WaterBalanceResultsOutput.from(balance.result()),
                new WaterBalanceControlOutput(
                        balance.calculatedAt(),
                        balance.methodologyId(),
                        balance.methodologyVersion(),
                        balance.revision(),
                        balance.current()));
    }
}
