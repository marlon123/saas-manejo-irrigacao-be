package com.irrigation.infrastructure.persistence.mapper;

import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem;
import com.irrigation.domain.waterbalance.PivotConfiguration;
import com.irrigation.domain.waterbalance.PivotTimingResult;
import com.irrigation.domain.waterbalance.PivotTimingStatus;
import com.irrigation.domain.model.valueobjects.ManualIrrigationDepth;
import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.BulkDensity;
import com.irrigation.domain.model.valueobjects.CycleDay;
import com.irrigation.domain.model.valueobjects.EtpDepth;
import com.irrigation.domain.model.valueobjects.GravimetricWaterContent;
import com.irrigation.domain.model.valueobjects.Kc;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.domain.model.valueobjects.PrecipitationDepth;
import com.irrigation.domain.model.valueobjects.RootDepth;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import com.irrigation.domain.waterbalance.CycleContext;
import com.irrigation.domain.waterbalance.NoRecommendationReason;
import com.irrigation.domain.waterbalance.WaterBalanceInputs;
import com.irrigation.domain.waterbalance.WaterBalanceResult;
import com.irrigation.infrastructure.persistence.entity.DailyWaterBalanceEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Testes de ida e volta do {@link DailyWaterBalancePersistenceMapper} (Req 12.11).
 *
 * <p>Os valores numéricos são comparados com {@code compareTo}, nunca com {@code equals}, porque
 * {@code 1.50} e {@code 1.5} são iguais em valor mas diferentes em escala.
 */
class DailyWaterBalancePersistenceMapperTest {

    private static final Instant CALCULATED_AT = Instant.parse("2026-03-10T12:34:56.789Z");

    private final DailyWaterBalancePersistenceMapper mapper = new DailyWaterBalancePersistenceMapper();

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static WaterBalanceInputs inputs(boolean firstDay, BigDecimal previousAfdFinal) {
        return new WaterBalanceInputs(
                new EtpDepth(bd("5.25")),
                new PrecipitationDepth(bd("1.50")),
                new ManualIrrigationDepth(bd("2.75")),
                new GravimetricWaterContent(bd("30.50")),
                new GravimetricWaterContent(bd("15.25")),
                new BulkDensity(bd("1.350")),
                new RootDepth(bd("400.00")),
                new Kc(bd("1.05")),
                new AvailabilityFactor(bd("0.3333")),
                new SprinklerRate(bd("12.5000")),
                firstDay,
                previousAfdFinal,
                cycleContext(firstDay));
    }

    private static CycleContext cycleContext(boolean firstDay) {
        return firstDay
                ? new CycleContext(new CycleDay(1), new MinIrrigationInterval(4), 0)
                : new CycleContext(new CycleDay(7), new MinIrrigationInterval(4), 3);
    }

    private static DailyWaterBalance balance(WaterBalanceInputs inputs, WaterBalanceResult result,
                                             int revision, boolean current) {
        return new DailyWaterBalance(
                UUID.randomUUID(), UUID.randomUUID(), LocalDate.of(2026, 3, 10),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                inputs, result, CALCULATED_AT,
                "test-methodology", "1.0.0", revision, current);
    }

    private static void assertSameValue(BigDecimal actual, BigDecimal expected) {
        assertThat(actual).isNotNull();
        assertThat(actual.compareTo(expected))
                .as("esperado %s, obtido %s", expected, actual)
                .isZero();
    }

    private static void assertSameResult(WaterBalanceResult actual, WaterBalanceResult expected) {
        assertSameValue(actual.etc(), expected.etc());
        assertSameValue(actual.cad(), expected.cad());
        assertSameValue(actual.afdInitial(), expected.afdInitial());
        assertSameValue(actual.afdFinal(), expected.afdFinal());
        assertSameValue(actual.waterDeficit(), expected.waterDeficit());
        assertSameValue(actual.operatingTimeHours(), expected.operatingTimeHours());
        assertThat(actual.recommended()).isEqualTo(expected.recommended());
        assertThat(actual.noRecommendationReason()).isEqualTo(expected.noRecommendationReason());
    }

    private static void assertSameInputs(WaterBalanceInputs actual, WaterBalanceInputs expected) {
        assertSameValue(actual.etp().value(), expected.etp().value());
        assertSameValue(actual.precipitation().value(), expected.precipitation().value());
        assertSameValue(actual.manualIrrigation().value(), expected.manualIrrigation().value());
        assertSameValue(actual.fieldCapacity().value(), expected.fieldCapacity().value());
        assertSameValue(actual.permanentWiltingPoint().value(), expected.permanentWiltingPoint().value());
        assertSameValue(actual.bulkDensity().value(), expected.bulkDensity().value());
        assertSameValue(actual.rootDepth().value(), expected.rootDepth().value());
        assertSameValue(actual.kc().value(), expected.kc().value());
        assertSameValue(actual.availabilityFactor().value(), expected.availabilityFactor().value());
        assertSameValue(actual.sprinklerRate().value(), expected.sprinklerRate().value());
        assertThat(actual.firstDayOfFirstPlan()).isEqualTo(expected.firstDayOfFirstPlan());
        assertThat(actual.cycleContext()).isEqualTo(expected.cycleContext());
        if (expected.previousAfdFinal() == null) {
            assertThat(actual.previousAfdFinal()).isNull();
        } else {
            assertSameValue(actual.previousAfdFinal(), expected.previousAfdFinal());
        }
    }

    private void assertRoundTrip(DailyWaterBalance original) {
        DailyWaterBalance restored = mapper.toDomain(mapper.toEntity(original));

        assertThat(restored.id()).isEqualTo(original.id());
        assertThat(restored.areaId()).isEqualTo(original.areaId());
        assertThat(restored.date()).isEqualTo(original.date());
        assertThat(restored.cropId()).isEqualTo(original.cropId());
        assertThat(restored.soilProfileId()).isEqualTo(original.soilProfileId());
        assertThat(restored.managementPlanId()).isEqualTo(original.managementPlanId());
        assertThat(restored.calculatedAt()).isEqualTo(original.calculatedAt());
        assertThat(restored.methodologyId()).isEqualTo(original.methodologyId());
        assertThat(restored.methodologyVersion()).isEqualTo(original.methodologyVersion());
        assertThat(restored.revision()).isEqualTo(original.revision());
        assertThat(restored.current()).isEqualTo(original.current());
        assertSameInputs(restored.inputs(), original.inputs());
        assertSameResult(restored.result(), original.result());
    }

    @Test
    @DisplayName("ida e volta preserva AFDi e AFDf com escala 13 (CAD × F com F de 4 casas)")
    void roundTripPreservesScale13InAfdValues() {
        // CAD = (30.50 - 15.25) / 100 * 1.350 * 400.00 = 82.35; AFD = CAD × 0.3333
        BigDecimal cad = bd("82.3500000000000");
        BigDecimal afdInitial = bd("27.4472550000000");
        BigDecimal afdFinal = bd("21.1234567890123");
        BigDecimal deficit = afdInitial.subtract(afdFinal);
        WaterBalanceResult result = new WaterBalanceResult(
                bd("5.5125000000000"), cad, afdInitial, afdFinal, deficit,
                true, null, bd("1.6900000000"));
        DailyWaterBalance original = balance(inputs(false, afdInitial), result, 1, true);

        DailyWaterBalanceEntity entity = mapper.toEntity(original);

        assertThat(entity.getAfdInitialMm().scale()).isEqualTo(13);
        assertThat(entity.getAfdFinalMm().scale()).isEqualTo(13);
        assertRoundTrip(original);
    }

    @Test
    @DisplayName("ida e volta preserva as 13 casas de uma AFDf sem zeros à direita")
    void roundTripPreservesAllThirteenDecimals() {
        BigDecimal afdInitial = bd("12.3456789012345");
        BigDecimal afdFinal = bd("9.8765432109876");
        WaterBalanceResult result = new WaterBalanceResult(
                bd("4.0000000000001"), bd("50.1234567890123"), afdInitial, afdFinal,
                afdInitial.subtract(afdFinal), true, null, bd("0.2380952381"));
        DailyWaterBalance restored = mapper.toDomain(mapper.toEntity(
                balance(inputs(false, afdInitial), result, 1, true)));

        assertThat(restored.result().afdInitial().toPlainString()).isEqualTo("12.3456789012345");
        assertThat(restored.result().afdFinal().toPlainString()).isEqualTo("9.8765432109876");
    }

    @Test
    @DisplayName("ida e volta preserva AFDf negativa")
    void roundTripPreservesNegativeAfdFinal() {
        BigDecimal afdInitial = bd("3.0000000000000");
        BigDecimal afdFinal = bd("-4.2500000000000");
        WaterBalanceResult result = new WaterBalanceResult(
                bd("7.2500000000000"), bd("82.3500000000000"), afdInitial, afdFinal,
                afdInitial.subtract(afdFinal), true, null, bd("0.5800000000"));
        DailyWaterBalance original = balance(inputs(false, afdInitial), result, 1, true);

        assertRoundTrip(original);
        assertThat(mapper.toDomain(mapper.toEntity(original)).result().afdFinal().signum()).isNegative();
    }

    @Test
    @DisplayName("ida e volta preserva AFDf maior que a CAD, sem limitar o valor")
    void roundTripPreservesAfdFinalAboveCad() {
        BigDecimal cad = bd("82.3500000000000");
        BigDecimal afdInitial = bd("27.4472550000000");
        BigDecimal afdFinal = bd("130.0000000000001");
        WaterBalanceResult result = new WaterBalanceResult(
                bd("1.0000000000000"), cad, afdInitial, afdFinal,
                afdInitial.subtract(afdFinal), false, null, bd("0.0000000000"));
        DailyWaterBalance original = balance(inputs(false, afdInitial), result, 1, true);

        assertRoundTrip(original);
        DailyWaterBalance restored = mapper.toDomain(mapper.toEntity(original));
        assertThat(restored.result().afdFinal().compareTo(restored.result().cad())).isPositive();
        assertThat(restored.result().waterDeficit().signum()).isNegative();
    }

    @Test
    @DisplayName("primeiro dia: motivo FIRST_DAY_OF_FIRST_CYCLE e I são preservados, sem AFDf anterior")
    void firstDayPreservesReasonAndWaterDeficit() {
        BigDecimal afdInitial = bd("27.4472550000000");
        BigDecimal afdFinal = bd("20.0000000000000");
        BigDecimal deficit = afdInitial.subtract(afdFinal);
        WaterBalanceResult result = new WaterBalanceResult(
                bd("5.5125000000000"), bd("82.3500000000000"), afdInitial, afdFinal, deficit,
                false, NoRecommendationReason.FIRST_DAY_OF_FIRST_CYCLE, bd("0.0000000000"));
        DailyWaterBalance original = balance(inputs(true, null), result, 1, true);

        DailyWaterBalanceEntity entity = mapper.toEntity(original);
        assertThat(entity.getNoRecommendationReason()).isEqualTo("FIRST_DAY_OF_FIRST_CYCLE");

        DailyWaterBalance restored = mapper.toDomain(entity);
        assertThat(restored.inputs().firstDayOfFirstPlan()).isTrue();
        assertThat(restored.inputs().previousAfdFinal()).isNull();
        assertThat(restored.result().noRecommendationReason())
                .isEqualTo(NoRecommendationReason.FIRST_DAY_OF_FIRST_CYCLE);
        assertThat(restored.result().recommended()).isFalse();
        assertSameValue(restored.result().waterDeficit(), deficit);
        assertRoundTrip(original);
    }

    @Test
    @DisplayName("primeiro dia com I negativa preserva o sinal e o motivo")
    void firstDayWithNegativeWaterDeficitIsPreserved() {
        BigDecimal afdInitial = bd("10.0000000000000");
        BigDecimal afdFinal = bd("15.5000000000000");
        WaterBalanceResult result = new WaterBalanceResult(
                bd("0.0000000000000"), bd("82.3500000000000"), afdInitial, afdFinal,
                afdInitial.subtract(afdFinal), false,
                NoRecommendationReason.FIRST_DAY_OF_FIRST_CYCLE, bd("0.0000000000"));
        DailyWaterBalance original = balance(inputs(true, null), result, 1, true);

        assertRoundTrip(original);
        assertThat(mapper.toDomain(mapper.toEntity(original)).result().waterDeficit().signum()).isNegative();
    }

    @Test
    @DisplayName("dia seguinte: AFDf anterior é reconstruída como a AFDi e o motivo fica nulo")
    void nextDayRebuildsPreviousAfdFinalFromAfdInitial() {
        BigDecimal afdInitial = bd("20.0000000000000");
        BigDecimal afdFinal = bd("14.1234567890123");
        WaterBalanceResult result = new WaterBalanceResult(
                bd("5.5125000000000"), bd("82.3500000000000"), afdInitial, afdFinal,
                afdInitial.subtract(afdFinal), true, null, bd("0.4700000000"));
        DailyWaterBalance original = balance(inputs(false, afdInitial), result, 1, true);

        DailyWaterBalance restored = mapper.toDomain(mapper.toEntity(original));

        assertThat(restored.inputs().firstDayOfFirstPlan()).isFalse();
        assertThat(restored.inputs().previousAfdFinal()).isNotNull();
        assertSameValue(restored.inputs().previousAfdFinal(), afdInitial);
        assertThat(restored.result().noRecommendationReason()).isNull();
        assertRoundTrip(original);
    }

    @Test
    @DisplayName("tempo de funcionamento mantém a escala 10")
    void operatingTimePreservesScale10() {
        BigDecimal operatingTime = bd("1.2345678901");
        BigDecimal afdInitial = bd("20.0000000000000");
        BigDecimal afdFinal = bd("14.0000000000000");
        WaterBalanceResult result = new WaterBalanceResult(
                bd("5.0000000000000"), bd("82.3500000000000"), afdInitial, afdFinal,
                afdInitial.subtract(afdFinal), true, null, operatingTime);
        DailyWaterBalance original = balance(inputs(false, afdInitial), result, 1, true);

        DailyWaterBalanceEntity entity = mapper.toEntity(original);

        assertThat(entity.getOperatingTimeHours().scale()).isEqualTo(10);
        assertSameValue(entity.getOperatingTimeHours(), operatingTime);
        DailyWaterBalance restored = mapper.toDomain(entity);
        assertThat(restored.result().operatingTimeHours().scale()).isEqualTo(10);
        assertSameValue(restored.result().operatingTimeHours(), operatingTime);
    }

    @Test
    @DisplayName("revision e current são preservados, inclusive em revisão antiga não corrente")
    void revisionAndCurrentArePreserved() {
        BigDecimal afdInitial = bd("20.0000000000000");
        BigDecimal afdFinal = bd("14.0000000000000");
        WaterBalanceResult result = new WaterBalanceResult(
                bd("5.0000000000000"), bd("82.3500000000000"), afdInitial, afdFinal,
                afdInitial.subtract(afdFinal), true, null, bd("0.4800000000"));
        DailyWaterBalance current = balance(inputs(false, afdInitial), result, 3, true);
        DailyWaterBalance old = current.markNotCurrent();

        DailyWaterBalance restoredCurrent = mapper.toDomain(mapper.toEntity(current));
        DailyWaterBalance restoredOld = mapper.toDomain(mapper.toEntity(old));

        assertThat(restoredCurrent.revision()).isEqualTo(3);
        assertThat(restoredCurrent.current()).isTrue();
        assertThat(restoredOld.revision()).isEqualTo(3);
        assertThat(restoredOld.current()).isFalse();
    }

    @Test
    @DisplayName("instante do cálculo volta igual, convertido por UTC")
    void calculatedAtIsStoredInUtc() {
        BigDecimal afdInitial = bd("20.0000000000000");
        WaterBalanceResult result = new WaterBalanceResult(
                bd("5.0000000000000"), bd("82.3500000000000"), afdInitial, bd("14.0000000000000"),
                bd("6.0000000000000"), true, null, bd("0.4800000000"));
        DailyWaterBalanceEntity entity = mapper.toEntity(
                balance(inputs(false, afdInitial), result, 1, true));

        assertThat(entity.getCalculatedAt())
                .isEqualTo(LocalDateTime.ofInstant(CALCULATED_AT, ZoneOffset.UTC));
        assertThat(mapper.toDomain(entity).calculatedAt()).isEqualTo(CALCULATED_AT);
    }

    @Test
    @DisplayName("toEntity grava cycle_day, TR e dias desde a referencia e nao grava cycle_day_tr")
    void toEntityWritesTheCycleContextColumnsAndNotTheLegacyColumn() {
        BigDecimal afdInitial = bd("20.0000000000000");
        WaterBalanceResult result = new WaterBalanceResult(
                bd("5.0000000000000"), bd("82.3500000000000"), afdInitial, bd("14.0000000000000"),
                bd("6.0000000000000"), true, null, bd("0.4800000000"));

        DailyWaterBalanceEntity entity = mapper.toEntity(balance(inputs(false, afdInitial), result, 1, true));

        assertThat(entity.getCycleDay()).isEqualTo(7);
        assertThat(entity.getMinIrrigationIntervalDays()).isEqualTo(4);
        assertThat(entity.getDaysSinceReference()).isNull(); // conceito removido: coluna legado não é escrita
        assertThat(entity.getAppliedDepth()).isEqualByComparingTo("0"); // LA do resultado (0 aqui)
        assertThat(entity.getCycleDayTr()).isNull();
    }

    @Test
    @DisplayName("toEntity recusa balanco sem contexto do ciclo")
    void toEntityRejectsBalanceWithoutCycleContext() {
        WaterBalanceInputs withContext = inputs(false, bd("20"));
        WaterBalanceInputs legacy = new WaterBalanceInputs(withContext.etp(), withContext.precipitation(),
                withContext.manualIrrigation(), withContext.fieldCapacity(), withContext.permanentWiltingPoint(),
                withContext.bulkDensity(), withContext.rootDepth(), withContext.kc(),
                withContext.availabilityFactor(), withContext.sprinklerRate(), false, bd("20"), null);
        WaterBalanceResult result = new WaterBalanceResult(
                bd("5"), bd("82"), bd("20"), bd("14"), bd("6"), true, null, bd("0.48"));

        assertThatThrownBy(() -> mapper.toEntity(balance(legacy, result, 1, true)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("toEntity grava as colunas do pivô e o sistema, e toDomain as lê de volta")
    void pivotColumnsAreWrittenAndRead() {
        PivotConfiguration configuration = new PivotConfiguration(85, bd("2.6"), bd("8.75"));
        PivotTimingResult pivot = new PivotTimingResult(PivotTimingStatus.CONFIGURATION_FOUND, configuration);
        BigDecimal afdInitial = bd("20.0000000000000");
        WaterBalanceResult result = new WaterBalanceResult(
                bd("5.0000000000000"), bd("82.3500000000000"), afdInitial, bd("14.0000000000000"),
                bd("6.0000000000000"), bd("6.0"), true, null, bd("8.7500000000"),
                pivot, ManagementPlanIrrigationSystem.CENTER_PIVOT);

        DailyWaterBalanceEntity entity = mapper.toEntity(balance(inputs(false, afdInitial), result, 1, true));

        assertThat(entity.getIrrigationSystem()).isEqualTo(ManagementPlanIrrigationSystem.CENTER_PIVOT);
        assertThat(entity.getPivotTimingStatus()).isEqualTo("CONFIGURATION_FOUND");
        assertThat(entity.getPivotSpeedPercent()).isEqualTo(85);
        assertThat(entity.getPivotDepthMm()).isEqualTo(bd("2.6"));
        assertThat(entity.getPivotLapTimeHours()).isEqualTo(bd("8.75"));

        DailyWaterBalance restored = mapper.toDomain(entity);
        assertThat(restored.result().pivotTiming()).isEqualTo(pivot);
        assertThat(restored.result().irrigationSystem()).isEqualTo(ManagementPlanIrrigationSystem.CENTER_PIVOT);
    }

    @Test
    @DisplayName("toEntity de balanço com SPRINKLER e sem pivô deixa as quatro colunas do pivô nulas")
    void sprinklerBalanceLeavesPivotColumnsNull() {
        BigDecimal afdInitial = bd("20.0000000000000");
        WaterBalanceResult result = new WaterBalanceResult(
                bd("5.0000000000000"), bd("82.3500000000000"), afdInitial, bd("14.0000000000000"),
                bd("6.0000000000000"), bd("6.0"), true, null, bd("0.4800000000"),
                null, ManagementPlanIrrigationSystem.SPRINKLER);

        DailyWaterBalanceEntity entity = mapper.toEntity(balance(inputs(false, afdInitial), result, 1, true));

        assertThat(entity.getIrrigationSystem()).isEqualTo(ManagementPlanIrrigationSystem.SPRINKLER);
        assertThat(entity.getPivotTimingStatus()).isNull();
        assertThat(entity.getPivotSpeedPercent()).isNull();
        assertThat(entity.getPivotDepthMm()).isNull();
        assertThat(entity.getPivotLapTimeHours()).isNull();
        assertThat(mapper.toDomain(entity).result().irrigationSystem())
                .isEqualTo(ManagementPlanIrrigationSystem.SPRINKLER);
    }

    @Test
    @DisplayName("toDomain de entidade sem as colunas novas devolve pivotTiming e irrigationSystem nulos")
    void toDomainOfEntityWithoutPivotColumnsHasNullPivotAndSystem() {
        BigDecimal afdInitial = bd("20.0000000000000");
        WaterBalanceResult result = new WaterBalanceResult(
                bd("5.0000000000000"), bd("82.3500000000000"), afdInitial, bd("14.0000000000000"),
                bd("6.0000000000000"), true, null, bd("0.4800000000"));
        DailyWaterBalanceEntity entity = mapper.toEntity(balance(inputs(false, afdInitial), result, 1, true));

        DailyWaterBalance restored = mapper.toDomain(entity);

        assertThat(entity.getIrrigationSystem()).isNull();
        assertThat(entity.getPivotTimingStatus()).isNull();
        assertThat(restored.result().pivotTiming()).isNull();
        assertThat(restored.result().irrigationSystem()).isNull();
        assertSameValue(restored.result().operatingTimeHours(), bd("0.4800000000"));
    }

    @Test
    @DisplayName("toDomain de balanco legado (cycle_day nulo) devolve contexto nulo e ignora cycle_day_tr")
    void toDomainOfLegacyBalanceHasNullContextAndIgnoresLegacyCycleDay() {
        BigDecimal afdInitial = bd("20.0000000000000");
        WaterBalanceResult result = new WaterBalanceResult(
                bd("5.0000000000000"), bd("82.3500000000000"), afdInitial, bd("14.0000000000000"),
                bd("6.0000000000000"), true, null, bd("0.4800000000"));
        DailyWaterBalanceEntity entity = mapper.toEntity(balance(inputs(false, afdInitial), result, 1, true));
        entity.setCycleDay(null);
        entity.setMinIrrigationIntervalDays(null);
        entity.setDaysSinceReference(null);
        entity.setCycleDayTr(5);

        DailyWaterBalance restored = mapper.toDomain(entity);

        assertThat(restored.inputs().cycleContext()).isNull();
        assertThat(restored.result().recommended()).isTrue();
    }
}
