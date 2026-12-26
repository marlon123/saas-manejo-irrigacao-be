package com.irrigation.infrastructure.persistence.mapper;

import com.irrigation.application.dto.ManagementPlanOutput;
import com.irrigation.domain.model.ManagementPlan;
import com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem;
import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static com.irrigation.support.TestData.bd;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Feature: center-pivot-irrigation-timing, Property 15: Ida e volta do plano com o sistema de irrigação
 * <p>
 * Para qualquer plano válido com qualquer sistema de irrigação, converter em entidade e de volta ao domínio
 * devolve o mesmo {@code irrigationSystem}, e {@code ManagementPlanOutput.from} devolve o mesmo valor.
 * <p>
 * <b>Validates: Requirements 10.8, 10.12, 10.13</b>
 */
class ManagementPlanIrrigationSystemPersistencePropertyTest {

    private final ManagementPlanPersistenceMapper mapper = new ManagementPlanPersistenceMapper();

    @Provide
    Arbitrary<ManagementPlan> plans() {
        Arbitrary<UUID> ids = Arbitraries.randomValue(random -> new UUID(random.nextLong(), random.nextLong()));
        Arbitrary<LocalDate> startDates = Arbitraries.integers().between(0, 3650)
                .map(days -> LocalDate.of(2020, 1, 1).plusDays(days));
        Arbitrary<Integer> endOffsets = Arbitraries.integers().between(0, 400).injectNull(0.4);
        Arbitrary<AvailabilityFactor> factors = Arbitraries.bigDecimals()
                .between(bd("0.0001"), bd("1")).ofScale(4).map(AvailabilityFactor::new);
        Arbitrary<SprinklerRate> rates = Arbitraries.bigDecimals()
                .between(bd("0.0001"), bd("500")).ofScale(4).map(SprinklerRate::new);
        Arbitrary<MinIrrigationInterval> intervals = Arbitraries.integers().between(1, 10)
                .map(MinIrrigationInterval::new);
        Arbitrary<ManagementPlanIrrigationSystem> systems = Arbitraries.of(ManagementPlanIrrigationSystem.class);

        Arbitrary<UUID[]> uuids = Combinators.combine(ids, ids, ids, ids)
                .as((a, b, c, d) -> new UUID[]{a, b, c, d});
        return Combinators.combine(uuids, startDates, endOffsets, factors, rates, intervals, systems)
                .as((u, start, offset, f, r, tr, system) -> new ManagementPlan(u[0], u[1], u[2], u[3], start,
                        start.plusDays(offset == null ? 0 : offset), offset == null, f, r, tr, system));
    }

    @Property(tries = 100)
    void entityRoundTripKeepsTheIrrigationSystem(@ForAll("plans") ManagementPlan plan) {
        ManagementPlan back = mapper.toDomain(mapper.toEntity(plan));

        assertThat(back.getIrrigationSystem()).isEqualTo(plan.getIrrigationSystem());
    }

    @Property(tries = 100)
    void outputKeepsTheIrrigationSystem(@ForAll("plans") ManagementPlan plan) {
        assertThat(ManagementPlanOutput.from(plan).irrigationSystem()).isEqualTo(plan.getIrrigationSystem());
    }

    @Property(tries = 100)
    void outputOfTheRoundTripKeepsTheIrrigationSystem(@ForAll("plans") ManagementPlan plan) {
        ManagementPlan back = mapper.toDomain(mapper.toEntity(plan));

        assertThat(ManagementPlanOutput.from(back).irrigationSystem()).isEqualTo(plan.getIrrigationSystem());
    }
}
