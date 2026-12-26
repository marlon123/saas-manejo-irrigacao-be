package com.irrigation.presentation.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Representação de um balanço hídrico diário, em três grupos: {@code inputs}, {@code results} e
 * {@code control}. Os valores já chegam arredondados para apresentação (Req 15.4 a 15.7).
 * {@code waterDeficitMm} (DH, resultado) e {@code manualIrrigationMm} (IM, entrada) são distintos.
 */
@Schema(description = "Balanço hídrico diário de uma área")
public record DailyWaterBalanceResponse(
        @Schema(description = "Identificador do registro") UUID id,
        @Schema(description = "Identificador da área") UUID areaId,
        @Schema(description = "Data do balanço", example = "2026-04-10") LocalDate date,
        @Schema(description = "Dia do ciclo derivado do plano (data − início do plano + 1); nulo em balanços anteriores à regra do intervalo", example = "42", nullable = true) Integer cycleDay,
        @Schema(description = "Plano de manejo usado") UUID managementPlanId,
        @Schema(description = "Cultura usada") UUID cropId,
        @Schema(description = "Perfil de solo usado") UUID soilProfileId,
        @Schema(description = "Entradas do cálculo (snapshot)") InputsResponse inputs,
        @Schema(description = "Resultados do cálculo") ResultsResponse results,
        @Schema(description = "Dados de controle da revisão") ControlResponse control) {

    /** Descrição de {@code pivotTiming}; reaplicada no esquema pelo {@code OpenApiConfig}, que a perde no $ref. */
    public static final String PIVOT_TIMING_DESCRIPTION = "Tempo de volta do pivô central. Nulo quando o dia não é recomendado, o plano do "
            + "dia é de aspersor ou o balanço é anterior à metodologia 4.0";

    @Schema(description = "Entradas do cálculo; valores em mm com 2 casas")
    public record InputsResponse(
            @Schema(description = "ETP em mm") BigDecimal etpMm,
            @Schema(description = "Precipitação P em mm") BigDecimal precipitationMm,
            @Schema(description = "Irrigação manual IM em mm") BigDecimal manualIrrigationMm,
            @Schema(description = "Capacidade de campo em %") BigDecimal fieldCapacityPct,
            @Schema(description = "Ponto de murcha permanente em %") BigDecimal wiltingPointPct,
            @Schema(description = "Densidade do solo em g/cm³") BigDecimal bulkDensityGCm3,
            @Schema(description = "Profundidade radicular Z em mm") BigDecimal rootDepthMm,
            @Schema(description = "Coeficiente de cultura Kc (adimensional)") BigDecimal kc,
            @Schema(description = "Fator de disponibilidade F (adimensional)") BigDecimal fFactor,
            @Schema(description = "Taxa do aspersor em mm/h; nula em dia de plano de pivô central sem taxa",
                nullable = true) BigDecimal sprinklerRateMmPerHour,
            @Schema(description = "Intervalo mínimo de rega TR do plano, em dias; nulo em balanços anteriores à regra do intervalo", example = "4", nullable = true)
            Integer minIrrigationIntervalDays,
            @Schema(description = "Dias desde a referência do intervalo; conceito removido na metodologia 3.0 — sempre nulo em balanços novos (dado legado apenas)", example = "3", nullable = true)
            Integer daysSinceReference,
            @Schema(description = "Sistema de irrigação do plano de manejo no momento do cálculo (SPRINKLER ou CENTER_PIVOT). É um instantâneo gravado com o balanço e não muda se o plano for alterado depois; nulo em balanços anteriores à metodologia 4.0", example = "CENTER_PIVOT", allowableValues = {"SPRINKLER", "CENTER_PIVOT"}, nullable = true)
            String irrigationSystem) {
    }

    @Schema(description = "Tempo de funcionamento. Em plano de pivô central com recomendação é o tempo de uma volta do pivô; em plano de aspersor é DH ÷ taxa do aspersor")
    public record OperatingTimeResponse(
            @Schema(description = "Tempo em horas, com 4 casas decimais", example = "2.5000") BigDecimal hours,
            @Schema(description = "Parte em horas inteiras", example = "2") int wholeHours,
            @Schema(description = "Minutos restantes", example = "30") int minutes) {
    }

    @Schema(description = "Resultados do cálculo; valores em mm com 2 casas (HALF_UP)")
    public record ResultsResponse(
            @Schema(description = "Evapotranspiração da cultura ETc em mm") BigDecimal etcMm,
            @Schema(description = "Capacidade de água disponível CAD em mm") BigDecimal cadMm,
            @Schema(description = "Água facilmente disponível inicial em mm") BigDecimal afdInitialMm,
            @Schema(description = "Água facilmente disponível final em mm") BigDecimal afdFinalMm,
            @Schema(description = "Déficit hídrico DH (resultado) em mm") BigDecimal waterDeficitMm,
            @Schema(description = "Lâmina Aplicada LA do dia em mm: IM + DH quando há recomendação; zero quando não há. Linhas anteriores à metodologia 3.0 são lidas como 0", example = "3.50", nullable = true)
            BigDecimal appliedDepthMm,
            @Schema(description = "Indica se há recomendação de irrigar") boolean irrigationRecommended,
            @Schema(description = "Motivo de não haver recomendação; nulo quando há. Valores legados: FIRST_DAY_OF_FIRST_CYCLE e MIN_IRRIGATION_INTERVAL_NOT_REACHED (não emitidos pela metodologia 3.0, que não define motivo para ausência por limiar)", nullable = true)
            String noRecommendationReason,
            @Schema(description = "Tempo de funcionamento do sistema. Em plano de pivô central com recomendação é o tempo de uma volta; em plano de aspersor, DH ÷ taxa do aspersor") OperatingTimeResponse operatingTime,
            @Schema(description = PIVOT_TIMING_DESCRIPTION, nullable = true)
            PivotTimingResponse pivotTiming) {
    }

    @Schema(description = "Tempo de volta do pivô central para a lâmina necessária (LA)")
    public record PivotTimingResponse(
            @Schema(description = "CONFIGURATION_FOUND: existe configuração que aplica a lâmina necessária em uma única volta. REIRRIGATION_REQUIRED: o pivô não aplica a lâmina necessária em uma única volta; aplica-se a lâmina máxima de 22,0 mm por volta e é necessário irrigar novamente", allowableValues = {"CONFIGURATION_FOUND", "REIRRIGATION_REQUIRED"}, example = "CONFIGURATION_FOUND") String status,
            @Schema(description = "Velocidade do pivô em % do percentímetro", example = "10") Integer speedPercent,
            @Schema(description = "Lâmina aplicada pelo pivô em uma volta, em mm por volta", example = "22.0") BigDecimal depthMm,
            @Schema(description = "Tempo de uma volta do pivô, em horas", example = "74.40") BigDecimal lapTimeHours) {
    }

    @Schema(description = "Dados de controle: metodologia, instante do cálculo, revisão e indicador de corrente")
    public record ControlResponse(
            @Schema(description = "Instante do cálculo (UTC)") Instant calculatedAt,
            @Schema(description = "Identificador da metodologia") String methodologyId,
            @Schema(description = "Versão da metodologia", example = "5.0") String methodologyVersion,
            @Schema(description = "Número da revisão, a partir de 1") int revision,
            @Schema(description = "Indica se esta é a revisão corrente") boolean current) {
    }
}
