package com.irrigation.application.dto;

import com.irrigation.domain.model.ManagementPlan;
import com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Representação de saída de um plano de manejo. {@code active} é a flag que define se o plano está ativo.
 * {@code fFactor} é adimensional e {@code sprinklerRateMmPerHour} está em mm/h (nulo em plano de pivô central sem taxa). {@code minIrrigationIntervalDays} é o TR, em dias.
 * {@code irrigationSystem} é o sistema de irrigação do plano ({@code SPRINKLER} ou {@code CENTER_PIVOT}).
 */
public record ManagementPlanOutput(
        UUID id,
        UUID areaId,
        UUID cropId,
        UUID soilProfileId,
        LocalDate startDate,
        LocalDate endDate,
        BigDecimal fFactor,
        BigDecimal sprinklerRateMmPerHour,
        int minIrrigationIntervalDays,
        ManagementPlanIrrigationSystem irrigationSystem,
        boolean active) {

    public static ManagementPlanOutput from(ManagementPlan plan) {
        return new ManagementPlanOutput(
                plan.getId(),
                plan.getAreaId(),
                plan.getCropId(),
                plan.getSoilProfileId(),
                plan.getStartDate(),
                plan.getEndDate(),
                plan.getAvailabilityFactor().value(),
                plan.getSprinklerRate() == null ? null : plan.getSprinklerRate().value(),
                plan.getMinIrrigationInterval().value(),
                plan.getIrrigationSystem(),
                plan.isActive());
    }
}
