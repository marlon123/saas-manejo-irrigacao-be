package com.irrigation.infrastructure.persistence.mapper;

import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem;
import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.BulkDensity;
import com.irrigation.domain.model.valueobjects.CycleDay;
import com.irrigation.domain.model.valueobjects.EtpDepth;
import com.irrigation.domain.model.valueobjects.GravimetricWaterContent;
import com.irrigation.domain.model.valueobjects.Kc;
import com.irrigation.domain.model.valueobjects.ManualIrrigationDepth;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.domain.model.valueobjects.PrecipitationDepth;
import com.irrigation.domain.model.valueobjects.RootDepth;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import com.irrigation.domain.waterbalance.CycleContext;
import com.irrigation.domain.waterbalance.PivotConfiguration;
import com.irrigation.domain.waterbalance.PivotDepthTable;
import com.irrigation.domain.waterbalance.PivotTimingResult;
import com.irrigation.domain.waterbalance.PivotTimingStatus;
import com.irrigation.domain.waterbalance.WaterBalanceInputs;
import com.irrigation.domain.waterbalance.WaterBalanceResult;
import com.irrigation.infrastructure.persistence.entity.DailyWaterBalanceEntity;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.PropertyDefaults;
import net.jqwik.api.Provide;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Propriedade 11: ida e volta do mapeamento de persistência do pivô. O balanço é convertido em
 * entidade e de volta ao domínio, e {@code pivotTiming} e {@code irrigationSystem} voltam iguais,
 * com os mesmos valores e escalas ({@code equals} de {@link BigDecimal} considera a escala).
 */
@PropertyDefaults(tries = 200)
class PivotTimingPersistenceMapperPropertyTest {

    private static final List<PivotConfiguration> ROWS = PivotDepthTable.standard().rows();
    private static final PivotConfiguration MAX = PivotDepthTable.standard().max();

    private final DailyWaterBalancePersistenceMapper mapper = new DailyWaterBalancePersistenceMapper();

    /** Cenário: índice 0 a 18 = linha com CONFIGURATION_FOUND; 19 = máxima com REIRRIGATION_REQUIRED; -1 = sem pivô. */
    private record Scenario(int pivotIndex, ManagementPlanIrrigationSystem systemWithoutPivot) {}

    @Provide
    Arbitrary<Scenario> scenarios() {
        Arbitrary<Integer> index = Arbitraries.integers().between(-1, ROWS.size());
        Arbitrary<ManagementPlanIrrigationSystem> system =
                Arbitraries.of(ManagementPlanIrrigationSystem.class).injectNull(0.3);
        return Combinators.combine(index, system).as(Scenario::new);
    }

    private static PivotTimingResult pivotFor(int index) {
        if (index < 0) {
            return null;
        }
        if (index == ROWS.size()) {
            return new PivotTimingResult(PivotTimingStatus.REIRRIGATION_REQUIRED, MAX);
        }
        return new PivotTimingResult(PivotTimingStatus.CONFIGURATION_FOUND, ROWS.get(index));
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static DailyWaterBalance balance(PivotTimingResult pivot, ManagementPlanIrrigationSystem system) {
        WaterBalanceInputs inputs = new WaterBalanceInputs(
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
                false,
                bd("20.0000000000000"),
                new CycleContext(new CycleDay(7), new MinIrrigationInterval(4)));
        boolean recommended = pivot != null;
        BigDecimal operatingTime = pivot != null
                ? pivot.lapTimeHours().setScale(10)
                : bd("0.0000000000");
        WaterBalanceResult result = new WaterBalanceResult(
                bd("5.5125000000000"), bd("82.3500000000000"), bd("20.0000000000000"),
                bd("14.0000000000000"), bd("6.0000000000000"),
                recommended ? bd("6.0") : BigDecimal.ZERO,
                recommended, null, operatingTime, pivot, system);
        return new DailyWaterBalance(
                UUID.randomUUID(), UUID.randomUUID(), LocalDate.of(2026, 3, 10),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                inputs, result, Instant.parse("2026-03-10T12:34:56.789Z"),
                "WATER_BALANCE_AFD", "4.0", 1, true);
    }

    // Feature: center-pivot-irrigation-timing, Property 11: Ida e volta do mapeamento de persistência do pivô
    /** **Validates: Requirements 6.6, 7.2, 12.12** */
    @Property
    void pivotTimingAndIrrigationSystemSurviveTheRoundTrip(@ForAll("scenarios") Scenario scenario) {
        PivotTimingResult pivot = pivotFor(scenario.pivotIndex());
        ManagementPlanIrrigationSystem system = pivot != null
                ? ManagementPlanIrrigationSystem.CENTER_PIVOT
                : scenario.systemWithoutPivot();
        DailyWaterBalance original = balance(pivot, system);

        DailyWaterBalanceEntity entity = mapper.toEntity(original);
        DailyWaterBalance restored = mapper.toDomain(entity);

        assertThat(entity.getIrrigationSystem()).isEqualTo(system);
        if (pivot == null) {
            assertThat(entity.getPivotTimingStatus()).isNull();
            assertThat(entity.getPivotSpeedPercent()).isNull();
            assertThat(entity.getPivotDepthMm()).isNull();
            assertThat(entity.getPivotLapTimeHours()).isNull();
            assertThat(restored.result().pivotTiming()).isNull();
        } else {
            assertThat(entity.getPivotTimingStatus()).isEqualTo(pivot.status().name());
            assertThat(entity.getPivotSpeedPercent()).isEqualTo(pivot.speedPercent());
            assertThat(entity.getPivotDepthMm()).isEqualTo(pivot.depthMm());
            assertThat(entity.getPivotLapTimeHours()).isEqualTo(pivot.lapTimeHours());
            PivotTimingResult back = restored.result().pivotTiming();
            assertThat(back).isNotNull();
            assertThat(back.status()).isEqualTo(pivot.status());
            assertThat(back.speedPercent()).isEqualTo(pivot.speedPercent());
            assertThat(back.depthMm()).isEqualTo(pivot.depthMm());
            assertThat(back.depthMm().scale()).isEqualTo(pivot.depthMm().scale());
            assertThat(back.lapTimeHours()).isEqualTo(pivot.lapTimeHours());
            assertThat(back.lapTimeHours().scale()).isEqualTo(pivot.lapTimeHours().scale());
            assertThat(back).isEqualTo(pivot);
        }
        assertThat(restored.result().irrigationSystem()).isEqualTo(system);
    }
}
