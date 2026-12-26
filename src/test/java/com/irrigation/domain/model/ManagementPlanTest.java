package com.irrigation.domain.model;

import static com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem.CENTER_PIVOT;
import static com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem.SPRINKLER;

import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.support.TestData;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.UUID;

import static com.irrigation.support.TestData.bd;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Invariantes do agregado {@link ManagementPlan} (Req 4.1 a 4.5, A-02). */
class ManagementPlanTest {

    private static final LocalDate START = LocalDate.of(2026, 1, 10);

    private ManagementPlan activePlan() {
        return TestData.managementPlan(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), START);
    }

    @Test
    void planWithActiveFlagIsActive() {
        ManagementPlan plan = activePlan();

        assertThat(plan.isActive()).isTrue();
        assertThat(plan.getEndDate()).isNotNull();
        assertThat(plan.getAvailabilityFactor().value()).isEqualByComparingTo("0.5");
        assertThat(plan.getSprinklerRate().value()).isEqualByComparingTo("10");
    }

    @Test
    void planWithActiveFalseIsNotActive() {
        ManagementPlan plan = TestData.managementPlan(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                START, START.plusDays(5));

        assertThat(plan.isActive()).isFalse();
    }

    @Test
    void constructorRejectsMissingRequiredReferencesAndParameters() {
        AvailabilityFactor f = new AvailabilityFactor(bd("0.5"));
        SprinklerRate r = new SprinklerRate(bd("10"));
        UUID id = UUID.randomUUID();

        assertThatThrownBy(() -> new ManagementPlan(null, id, id, id, START, java.time.LocalDate.of(2999, 12, 31), true, f, r, new MinIrrigationInterval(4), SPRINKLER)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ManagementPlan(id, null, id, id, START, java.time.LocalDate.of(2999, 12, 31), true, f, r, new MinIrrigationInterval(4), SPRINKLER)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ManagementPlan(id, id, null, id, START, java.time.LocalDate.of(2999, 12, 31), true, f, r, new MinIrrigationInterval(4), SPRINKLER)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ManagementPlan(id, id, id, null, START, java.time.LocalDate.of(2999, 12, 31), true, f, r, new MinIrrigationInterval(4), SPRINKLER)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ManagementPlan(id, id, id, id, null, java.time.LocalDate.of(2999, 12, 31), true, f, r, new MinIrrigationInterval(4), SPRINKLER)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ManagementPlan(id, id, id, id, START, java.time.LocalDate.of(2999, 12, 31), true, null, r, new MinIrrigationInterval(4), SPRINKLER)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ManagementPlan(id, id, id, id, START, java.time.LocalDate.of(2999, 12, 31), true, f, null, new MinIrrigationInterval(4), SPRINKLER)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void constructorRejectsEndDateBeforeStartDateAndAcceptsEqual() {
        UUID id = UUID.randomUUID();
        AvailabilityFactor f = new AvailabilityFactor(bd("0.5"));
        SprinklerRate r = new SprinklerRate(bd("10"));

        assertThatThrownBy(() -> new ManagementPlan(id, id, id, id, START, START.minusDays(1), false, f, r, new MinIrrigationInterval(4), SPRINKLER))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new ManagementPlan(id, id, id, id, START, START, false, f, r, new MinIrrigationInterval(4), SPRINKLER).getEndDate()).isEqualTo(START);
    }

    @Test
    void closeSetsTheEndDate() {
        ManagementPlan plan = activePlan();

        plan.close(START.plusDays(30));

        assertThat(plan.getEndDate()).isEqualTo(START.plusDays(30));
        // só a flag define se o plano está ativo: mudar a data final não a altera
        assertThat(plan.isActive()).isTrue();
    }

    @Test
    void closeOnTheStartDateIsAccepted() {
        ManagementPlan plan = activePlan();

        plan.close(START);

        assertThat(plan.getEndDate()).isEqualTo(START);
    }

    @Test
    void closeRejectsNullAndDateBeforeStartAndKeepsThePlanActive() {
        ManagementPlan plan = activePlan();

        assertThatThrownBy(() -> plan.close(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> plan.close(START.minusDays(1))).isInstanceOf(IllegalArgumentException.class);
        assertThat(plan.isActive()).isTrue();
    }

    @Test
    void updateParametersReplacesBothValues() {
        ManagementPlan plan = activePlan();

        plan.updateParameters(new AvailabilityFactor(bd("0.7")), new SprinklerRate(bd("12.5")), plan.getMinIrrigationInterval(), SPRINKLER);

        assertThat(plan.getAvailabilityFactor().value()).isEqualByComparingTo("0.7");
        assertThat(plan.getSprinklerRate().value()).isEqualByComparingTo("12.5");
    }

    @Test
    void updateParametersIsAtomicWhenOneValueIsMissing() {
        ManagementPlan plan = activePlan();

        assertThatThrownBy(() -> plan.updateParameters(new AvailabilityFactor(bd("0.9")), null, plan.getMinIrrigationInterval(), SPRINKLER))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> plan.updateParameters(null, new SprinklerRate(bd("99")), plan.getMinIrrigationInterval(), SPRINKLER))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(plan.getAvailabilityFactor().value()).isEqualByComparingTo("0.5");
        assertThat(plan.getSprinklerRate().value()).isEqualByComparingTo("10");
    }

    @Test
    void newPlanKeepsTheMinIrrigationInterval() {
        assertThat(activePlan().getMinIrrigationInterval().value()).isEqualTo(4);
    }

    @Test
    void constructorRejectsMissingMinIrrigationInterval() {
        UUID id = UUID.randomUUID();
        AvailabilityFactor f = new AvailabilityFactor(bd("0.5"));
        SprinklerRate r = new SprinklerRate(bd("10"));

        assertThatThrownBy(() -> new ManagementPlan(id, id, id, id, START, java.time.LocalDate.of(2999, 12, 31), true, f, r, null, SPRINKLER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("TR");
    }

    @Test
    void updateParametersReplacesTheMinIrrigationInterval() {
        ManagementPlan plan = activePlan();

        plan.updateParameters(plan.getAvailabilityFactor(), plan.getSprinklerRate(), new MinIrrigationInterval(9), SPRINKLER);

        assertThat(plan.getMinIrrigationInterval().value()).isEqualTo(9);
    }

    @Test
    void updateParametersKeepsEverythingWhenTheMinIrrigationIntervalIsMissing() {
        ManagementPlan plan = activePlan();

        assertThatThrownBy(() -> plan.updateParameters(new AvailabilityFactor(bd("0.9")),
                new SprinklerRate(bd("12")), null, SPRINKLER)).isInstanceOf(IllegalArgumentException.class);

        assertThat(plan.getAvailabilityFactor().value()).isEqualByComparingTo("0.5");
        assertThat(plan.getSprinklerRate().value()).isEqualByComparingTo("10");
        assertThat(plan.getMinIrrigationInterval().value()).isEqualTo(4);
    }

    @Test
    void constructorRejectsMissingIrrigationSystem() {
        UUID id = UUID.randomUUID();
        AvailabilityFactor f = new AvailabilityFactor(bd("0.5"));
        SprinklerRate r = new SprinklerRate(bd("10"));

        assertThatThrownBy(() -> new ManagementPlan(id, id, id, id, START, java.time.LocalDate.of(2999, 12, 31), true, f, r, new MinIrrigationInterval(4), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sistema de irrigação");
        assertThatThrownBy(() -> new ManagementPlan(id, id, id, id, START, null, false, f, r, new MinIrrigationInterval(4), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void updateParametersWithNullIrrigationSystemThrowsAndChangesNothing() {
        ManagementPlan plan = activePlan();

        assertThatThrownBy(() -> plan.updateParameters(new AvailabilityFactor(bd("0.9")),
                new SprinklerRate(bd("12")), new MinIrrigationInterval(9), null))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(plan.getAvailabilityFactor().value()).isEqualByComparingTo("0.5");
        assertThat(plan.getSprinklerRate().value()).isEqualByComparingTo("10");
        assertThat(plan.getMinIrrigationInterval().value()).isEqualTo(4);
        assertThat(plan.getIrrigationSystem()).isEqualTo(SPRINKLER);
    }

    @Test
    void updateParametersSwitchesBetweenSprinklerAndCenterPivot() {
        ManagementPlan plan = activePlan();
        assertThat(plan.getIrrigationSystem()).isEqualTo(SPRINKLER);

        plan.updateParameters(plan.getAvailabilityFactor(), plan.getSprinklerRate(),
                plan.getMinIrrigationInterval(), CENTER_PIVOT);
        assertThat(plan.getIrrigationSystem()).isEqualTo(CENTER_PIVOT);

        plan.updateParameters(plan.getAvailabilityFactor(), plan.getSprinklerRate(),
                plan.getMinIrrigationInterval(), SPRINKLER);
        assertThat(plan.getIrrigationSystem()).isEqualTo(SPRINKLER);
    }

    @Test
    void validateIrrigationSystemAcceptsBothValuesAndRejectsNull() {
        assertThatCode(() -> ManagementPlan.validateIrrigationSystem(SPRINKLER)).doesNotThrowAnyException();
        assertThatCode(() -> ManagementPlan.validateIrrigationSystem(CENTER_PIVOT)).doesNotThrowAnyException();
        assertThatThrownBy(() -> ManagementPlan.validateIrrigationSystem(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void validateMinIrrigationIntervalAcceptsAValueAndRejectsNull() {
        assertThatCode(() -> ManagementPlan.validateMinIrrigationInterval(new MinIrrigationInterval(1)))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> ManagementPlan.validateMinIrrigationInterval(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void validateMethodsAcceptValidAndRejectInvalidValues() {
        assertThatCode(() -> ManagementPlan.validateStartDate(START)).doesNotThrowAnyException();
        assertThatThrownBy(() -> ManagementPlan.validateStartDate(null)).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> ManagementPlan.validateEndDate(START, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatCode(() -> ManagementPlan.validateEndDate(null, START)).doesNotThrowAnyException();
        assertThatCode(() -> ManagementPlan.validateEndDate(START, START)).doesNotThrowAnyException();
        assertThatThrownBy(() -> ManagementPlan.validateEndDate(START, START.minusDays(1)))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatCode(() -> ManagementPlan.validateAvailabilityFactor(new AvailabilityFactor(bd("1"))))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> ManagementPlan.validateAvailabilityFactor(null))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatCode(() -> ManagementPlan.validateSprinklerRate(new SprinklerRate(bd("500"))))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> ManagementPlan.validateSprinklerRate(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void valueObjectsRejectFactorAndRateOutOfRange() {
        assertThatThrownBy(() -> new AvailabilityFactor(bd("0"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AvailabilityFactor(bd("1.0001"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SprinklerRate(bd("0"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SprinklerRate(bd("500.01"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void activeFlagIsIndependentOfTheDates() {
        UUID id = UUID.randomUUID();
        AvailabilityFactor f = new AvailabilityFactor(bd("0.5"));
        SprinklerRate r = new SprinklerRate(bd("10"));
        ManagementPlan pastButActive = new ManagementPlan(id, id, id, id, START, START.plusDays(1), true, f, r,
                new MinIrrigationInterval(4), SPRINKLER);
        ManagementPlan coversButInactive = new ManagementPlan(id, id, id, id, START, START.plusYears(10), false, f, r,
                new MinIrrigationInterval(4), SPRINKLER);
        assertThat(pastButActive.isActive()).isTrue();
        assertThat(coversButInactive.isActive()).isFalse();
    }

    @Test
    void constructorRejectsMissingEndDate() {
        UUID id = UUID.randomUUID();
        assertThatThrownBy(() -> new ManagementPlan(id, id, id, id, START, null, true,
                new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("10")), new MinIrrigationInterval(4), SPRINKLER))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("data final");
    }}
