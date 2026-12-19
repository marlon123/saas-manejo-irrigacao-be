package com.irrigation.infrastructure.persistence.mapper;

import com.irrigation.domain.model.ManagementPlan;
import com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem;
import com.irrigation.infrastructure.persistence.entity.ManagementPlanEntity;
import com.irrigation.support.TestData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Mapeamento entre {@link ManagementPlan} e {@link ManagementPlanEntity}, com o sistema de irrigação (Req 10.8, 10.13). */
class ManagementPlanPersistenceMapperTest {

    private final ManagementPlanPersistenceMapper mapper = new ManagementPlanPersistenceMapper();

    private static ManagementPlan plan(ManagementPlanIrrigationSystem system) {
        ManagementPlan plan = TestData.managementPlan(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                LocalDate.of(2026, 1, 10));
        plan.updateParameters(plan.getAvailabilityFactor(), plan.getSprinklerRate(),
                plan.getMinIrrigationInterval(), system);
        return plan;
    }

    @ParameterizedTest
    @EnumSource(ManagementPlanIrrigationSystem.class)
    void toEntityCopiesTheIrrigationSystem(ManagementPlanIrrigationSystem system) {
        ManagementPlanEntity entity = mapper.toEntity(plan(system));

        assertThat(entity.getIrrigationSystem()).isEqualTo(system);
    }

    @ParameterizedTest
    @EnumSource(ManagementPlanIrrigationSystem.class)
    void toDomainCopiesTheIrrigationSystem(ManagementPlanIrrigationSystem system) {
        ManagementPlanEntity entity = mapper.toEntity(plan(ManagementPlanIrrigationSystem.SPRINKLER));
        entity.setIrrigationSystem(system);

        assertThat(mapper.toDomain(entity).getIrrigationSystem()).isEqualTo(system);
    }

    @ParameterizedTest
    @EnumSource(ManagementPlanIrrigationSystem.class)
    void roundTripKeepsEveryField(ManagementPlanIrrigationSystem system) {
        ManagementPlan original = plan(system);

        ManagementPlan back = mapper.toDomain(mapper.toEntity(original));

        assertThat(back.getId()).isEqualTo(original.getId());
        assertThat(back.getAreaId()).isEqualTo(original.getAreaId());
        assertThat(back.getCropId()).isEqualTo(original.getCropId());
        assertThat(back.getSoilProfileId()).isEqualTo(original.getSoilProfileId());
        assertThat(back.getStartDate()).isEqualTo(original.getStartDate());
        assertThat(back.getEndDate()).isEqualTo(original.getEndDate());
        assertThat(back.getAvailabilityFactor().value()).isEqualByComparingTo(original.getAvailabilityFactor().value());
        assertThat(back.getSprinklerRate().value()).isEqualByComparingTo(original.getSprinklerRate().value());
        assertThat(back.getMinIrrigationInterval().value()).isEqualTo(original.getMinIrrigationInterval().value());
        assertThat(back.getIrrigationSystem()).isEqualTo(system);
    }

    @Test
    void outputExposesTheIrrigationSystem() {
        assertThat(com.irrigation.application.dto.ManagementPlanOutput
                .from(plan(ManagementPlanIrrigationSystem.CENTER_PIVOT)).irrigationSystem())
                .isEqualTo(ManagementPlanIrrigationSystem.CENTER_PIVOT);
    }
}
