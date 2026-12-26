package com.irrigation.support;

import static com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem.SPRINKLER;

import com.irrigation.application.dto.AreaInput;
import com.irrigation.application.dto.CalculationParameters;
import com.irrigation.application.dto.CropInput;
import com.irrigation.application.dto.ManualIrrigationInput;
import com.irrigation.application.dto.CropStageInput;
import com.irrigation.application.dto.DailyWeatherInput;
import com.irrigation.application.dto.ManagementPlanInput;
import com.irrigation.domain.model.ManualIrrigation;
import com.irrigation.domain.model.DailyWeather;
import com.irrigation.domain.model.ManagementPlan;
import com.irrigation.domain.model.valueobjects.ManualIrrigationDepth;
import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.domain.model.valueobjects.CycleDay;
import com.irrigation.domain.model.valueobjects.EtpDepth;
import com.irrigation.domain.model.valueobjects.GravimetricWaterContent;
import com.irrigation.domain.waterbalance.CycleContext;
import com.irrigation.domain.waterbalance.WaterBalanceInputs;
import com.irrigation.domain.waterbalance.WaterBalanceResult;
import com.irrigation.domain.model.valueobjects.PrecipitationDepth;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import com.irrigation.application.dto.SoilProfileInput;
import com.irrigation.domain.calculation.MethodologyIdentifier;
import com.irrigation.domain.model.Area;
import com.irrigation.domain.model.Crop;
import com.irrigation.domain.model.CropStage;
import com.irrigation.domain.model.Recommendation;
import com.irrigation.domain.model.SoilProfile;
import com.irrigation.domain.model.enums.IrrigationSystemType;
import com.irrigation.domain.model.enums.MeasurementUnit;
import com.irrigation.domain.model.valueobjects.AreaInHectares;
import com.irrigation.domain.model.valueobjects.AvailableWater;
import com.irrigation.domain.model.valueobjects.BulkDensity;
import com.irrigation.domain.model.valueobjects.CalculationInput;
import com.irrigation.domain.model.valueobjects.CalculationResult;
import com.irrigation.domain.model.valueobjects.FlowRate;
import com.irrigation.domain.model.valueobjects.IrrigationEfficiency;
import com.irrigation.domain.model.valueobjects.Kc;
import com.irrigation.domain.model.valueobjects.RootDepth;
import com.irrigation.domain.model.valueobjects.VolumetricWaterContent;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Fábricas de dados válidos para os testes.
 */
public final class TestData {

    private TestData() {
    }

    public static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    // ---------------------------------------------------------------- Área

    public static Area area(UUID id, String name, String hectares) {
        return new Area(id, name, new AreaInHectares(bd(hectares)), null, "solo argiloso",
                IrrigationSystemType.DRIP, new FlowRate(bd("120.50")), new IrrigationEfficiency(bd("0.85")));
    }

    public static Area area() {
        return area(UUID.randomUUID(), "Talhão 1", "10.50");
    }

    public static AreaInput areaInput() {
        return new AreaInput("Talhão 1", bd("10.50"), bd("-23.5"), bd("-46.6"), "solo argiloso",
                IrrigationSystemType.DRIP, bd("120.50"), bd("0.85"));
    }

    // ------------------------------------------------------------- Cultura

    public static Crop crop() {
        return new Crop(UUID.randomUUID(), "Milho", "Híbrido", 120,
                List.of(new CropStage("Inicial", new Kc(bd("0.40")), 1),
                        new CropStage("Pleno", new Kc(bd("1.15")), 2)));
    }

    public static CropInput cropInput() {
        return new CropInput("Milho", "Híbrido", 120, List.of(
                new CropStageInput("Inicial", bd("0.40"), 1),
                new CropStageInput("Pleno", bd("1.15"), 2)), bd("1.00"), bd("400"));
        // Revisão A-01 (Req 2.10): kc e rootDepth passaram a ser obrigatórios na API de cultura.
    }

    // ---------------------------------------------------------------- Solo

    public static SoilProfile soilProfile() {
        return new SoilProfile(UUID.randomUUID(), "Argiloso",
                new VolumetricWaterContent(bd("0.35")), new VolumetricWaterContent(bd("0.18")),
                new BulkDensity(bd("1.30")), new RootDepth(bd("600.00")), new AvailableWater(bd("100.00")),
                MeasurementUnit.VOLUMETRIC_WATER_CONTENT, MeasurementUnit.GRAMS_PER_CUBIC_CENTIMETER,
                MeasurementUnit.MILLIMETERS, MeasurementUnit.MILLIMETERS);
    }

    public static SoilProfileInput soilProfileInput() {
        return new SoilProfileInput("Argiloso", bd("0.35"), bd("0.18"), bd("1.30"), bd("600.00"), bd("100.00"),
                MeasurementUnit.VOLUMETRIC_WATER_CONTENT, MeasurementUnit.GRAMS_PER_CUBIC_CENTIMETER,
                MeasurementUnit.MILLIMETERS, MeasurementUnit.MILLIMETERS);
    }

    // -------------------------------------------------------------- Cálculo

    public static CalculationInput calculationInput() {
        return new CalculationInput(bd("5"), new Kc(bd("1.0")), bd("5"), bd("0"), bd("50"), bd("100"),
                new IrrigationEfficiency(bd("0.8")), bd("20"), bd("25"), bd("10"), bd("100"), bd("2"));
    }

    public static CalculationParameters calculationParameters() {
        return CalculationParameters.from(calculationInput());
    }

    public static CalculationResult calculationResult() {
        return new CalculationResult(bd("20"), bd("2000"), bd("2"));
    }

    public static Recommendation recommendation(UUID areaId, LocalDateTime dateTime) {
        return new Recommendation(UUID.randomUUID(), areaId, dateTime, calculationInput(), calculationResult(),
                new MethodologyIdentifier("fake"), "1.0");
    }

    // ------------------------------------------------- Balanço hídrico (Fase 3)

    /** Data atual fixa dos testes do módulo de balanço hídrico. */
    public static final LocalDate TODAY = LocalDate.of(2026, 11, 11);

    /** Relógio fixo em UTC, em {@link #TODAY} ao meio-dia. */
    public static Clock fixedClock() {
        return Clock.fixed(TODAY.atTime(12, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    }

    /** Plano ativo (sem data final) com F = 0,5 e taxa = 10 mm/h. */
    public static ManagementPlan managementPlan(UUID areaId, UUID cropId, UUID soilProfileId, LocalDate startDate) {
        return new ManagementPlan(UUID.randomUUID(), areaId, cropId, soilProfileId, startDate, java.time.LocalDate.of(2999, 12, 31), true,
                new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("10")), new MinIrrigationInterval(4), SPRINKLER);
    }

    /** Plano encerrado em {@code endDate}. */
    public static ManagementPlan managementPlan(UUID areaId, UUID cropId, UUID soilProfileId,
                                                LocalDate startDate, LocalDate endDate) {
        return new ManagementPlan(UUID.randomUUID(), areaId, cropId, soilProfileId, startDate, endDate, false,
                new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("10")), new MinIrrigationInterval(4), SPRINKLER);
    }

    public static ManagementPlanInput managementPlanInput(UUID cropId, UUID soilProfileId, LocalDate startDate) {
        return new ManagementPlanInput(cropId, soilProfileId, startDate, java.time.LocalDate.of(2999, 12, 31), bd("0.5"), bd("10"), bd("4"), "SPRINKLER", true);
    }

    public static DailyWeather dailyWeather(UUID areaId, LocalDate date, String etpMm, String precipitationMm) {
        return new DailyWeather(UUID.randomUUID(), areaId, date, new EtpDepth(bd(etpMm)),
                new PrecipitationDepth(bd(precipitationMm)));
    }

    public static DailyWeatherInput dailyWeatherInput(LocalDate date, String etpMm, String precipitationMm) {
        return new DailyWeatherInput(date, bd(etpMm), bd(precipitationMm));
    }

    public static ManualIrrigation manualIrrigation(UUID areaId, LocalDate date, String depthMm) {
        return new ManualIrrigation(UUID.randomUUID(), areaId, date, new ManualIrrigationDepth(bd(depthMm)));
    }

    public static ManualIrrigationInput manualIrrigationInput(LocalDate date, String depthMm) {
        return new ManualIrrigationInput(date, bd(depthMm));
    }

    // ------------------------------------------------ Balanço hídrico (Fase 4)

    /** Dia 1 da série do Cenário A (requirements.md, seção 7); os 7 dias terminam antes de {@link #TODAY}. */
    public static final LocalDate SCENARIO_START = LocalDate.of(2026, 11, 1);

    /** ETP dos dias 1 a 7 do Cenário A (mm). */
    public static final List<String> SCENARIO_A_ETP = List.of("5.00", "6.25", "7.50", "6.25", "10.00", "5.00", "15.00");
    /** P dos dias 1 a 7 do Cenário A (mm). */
    public static final List<String> SCENARIO_A_PRECIPITATION = List.of("0", "0", "2", "0", "0", "0", "0");
    /** IM dos dias 1 a 7 do Cenário A (mm). */
    public static final List<String> SCENARIO_A_MANUAL_IRRIGATION = List.of("0", "0", "5", "0", "12", "0", "0");
    /** AFDi esperada nos dias 1 a 7 do Cenário A (mm). */
    public static final List<String> SCENARIO_A_AFD_INITIAL = List.of("36", "32", "27", "23", "36", "28", "24");
    /** AFDf esperada nos dias 1 a 7 do Cenário A (mm). */
    public static final List<String> SCENARIO_A_AFD_FINAL = List.of("32", "27", "23", "36", "28", "24", "24");
    /**
     * DH esperado nos dias 1 a 7 do Cenário A (mm), com TR = 4: no dia 1, AFDi − AFDf; a partir do dia 2,
     * CAD × F (36) − AFDf.
     */
    public static final List<String> SCENARIO_A_WATER_DEFICIT = List.of("4", "9", "13", "0", "8", "12", "12");
    /**
     * Recomendação esperada nos dias 1 a 7 do Cenário A com TR = 4: recomenda quando
     * DH >= 3 × TR = 12, isto é, os dias 3 (13), 6 (12) e 7 (12); LA = IM + DH nesses dias.
     */
    public static final List<Boolean> SCENARIO_A_RECOMMENDED =
            List.of(false, false, true, false, false, true, true);

    /** LA esperada nos dias 1 a 7 do Cenário A (mm): IM + DH quando recomendado; senão 0. */
    public static final List<String> SCENARIO_A_APPLIED_DEPTH =
            List.of("0", "0", "18", "0", "0", "12", "12");

    /** Data do dia {@code dayNumber} (1 a n) da série dos cenários. */
    public static LocalDate scenarioDate(int dayNumber) {
        return SCENARIO_START.plusDays(dayNumber - 1L);
    }

    /** Solo do Cenário A: CC = 30 %, PMP = 15 % (gravimétricos), D = 1,2 g/cm³; CAD = 72 mm com Z = 400 mm. */
    public static SoilProfile scenarioSoilProfile() {
        return new SoilProfile(UUID.randomUUID(), "Cenário A", null, null,
                new GravimetricWaterContent(bd("30")), new GravimetricWaterContent(bd("15")),
                new BulkDensity(bd("1.2")), null, null, null, null, null, null);
    }

    /** Cultura do Cenário A: KC = 0,8 e Z = 400 mm. */
    public static Crop scenarioCrop() {
        return new Crop(UUID.randomUUID(), "Cultura do Cenário A", null, 120, List.of(),
                new Kc(bd("0.8")), new RootDepth(bd("400")));
    }

    /** Plano do Cenário A: F = 0,50 e taxa do aspersor = 6 mm/h, ativo desde {@link #SCENARIO_START}. */
    public static ManagementPlan scenarioPlan(UUID areaId, UUID cropId, UUID soilProfileId) {
        return scenarioPlan(areaId, cropId, soilProfileId, SPRINKLER);
    }

    /** Plano do Cenario A com o sistema de irrigacao explicito. */
    public static ManagementPlan scenarioPlan(UUID areaId, UUID cropId, UUID soilProfileId,
                                              com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem system) {
        return new ManagementPlan(UUID.randomUUID(), areaId, cropId, soilProfileId, SCENARIO_START, java.time.LocalDate.of(2999, 12, 31), true,
                new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("6")), new MinIrrigationInterval(4), system);
    }

    /** Meteorologia dos {@code days} primeiros dias do Cenário A (1 a 7). */
    public static List<DailyWeather> scenarioWeather(UUID areaId, int days) {
        List<DailyWeather> list = new java.util.ArrayList<>();
        for (int i = 0; i < days; i++) {
            list.add(dailyWeather(areaId, scenarioDate(i + 1), SCENARIO_A_ETP.get(i),
                    SCENARIO_A_PRECIPITATION.get(i)));
        }
        return list;
    }

    /** Irrigação aplicada dos {@code days} primeiros dias do Cenário A; só os dias com IM maior que zero. */
    public static List<ManualIrrigation> scenarioManualIrrigations(UUID areaId, int days) {
        List<ManualIrrigation> list = new java.util.ArrayList<>();
        for (int i = 0; i < days; i++) {
            if (bd(SCENARIO_A_MANUAL_IRRIGATION.get(i)).signum() > 0) {
                list.add(manualIrrigation(areaId, scenarioDate(i + 1), SCENARIO_A_MANUAL_IRRIGATION.get(i)));
            }
        }
        return list;
    }

    /**
     * Balanço fictício, mas consistente, para testes de repositório: entradas e resultados mínimos válidos.
     * Use {@code current = false} e revisões maiores para simular o histórico.
     */
    public static DailyWaterBalance dailyWaterBalance(UUID areaId, UUID cropId, UUID soilProfileId, UUID planId,
                                                      LocalDate date, int revision, boolean current) {
        boolean first = false;
        WaterBalanceInputs inputs = new WaterBalanceInputs(
                new EtpDepth(bd("5")), new PrecipitationDepth(bd("0")), new ManualIrrigationDepth(bd("0")),
                new GravimetricWaterContent(bd("30")), new GravimetricWaterContent(bd("15")),
                new BulkDensity(bd("1.2")), new RootDepth(bd("400")), new Kc(bd("0.8")),
                new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("6")), first, bd("36"),
                new CycleContext(new CycleDay(1), new MinIrrigationInterval(1), 0));
        WaterBalanceResult result = new WaterBalanceResult(bd("4"), bd("72"), bd("36"), bd("32"), bd("4"),
                true, null, bd("0.6666666667"));
        return new DailyWaterBalance(UUID.randomUUID(), areaId, date, cropId, soilProfileId, planId,
                inputs, result, fixedClock().instant(), "water-balance", "2.0", revision, current);
    }

    /**
     * Contexto do ciclo neutro, para testes em que a regra do intervalo não importa: primeiro dia
     * ({@code cycleDay = 1}, referência na data) ou dia seguinte com TR = 1 e referência no dia anterior
     * ({@code cycleDay = 2}, {@code daysSinceReference = 1}), em que todo DH positivo recomenda.
     */
    public static CycleContext neutralCycleContext(boolean firstDay) {
        return firstDay
                ? new CycleContext(new CycleDay(1), new MinIrrigationInterval(1), 0)
                : new CycleContext(new CycleDay(2), new MinIrrigationInterval(1), 1);
    }

    /** Balanço corrente, revisão 1. */
    public static DailyWaterBalance dailyWaterBalance(UUID areaId, UUID planId, LocalDate date) {
        return dailyWaterBalance(areaId, UUID.randomUUID(), UUID.randomUUID(), planId, date, 1, true);
    }
}
