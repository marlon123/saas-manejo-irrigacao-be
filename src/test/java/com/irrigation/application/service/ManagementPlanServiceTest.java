package com.irrigation.application.service;

import com.irrigation.support.TestUsers;

import com.irrigation.application.dto.ManagementPlanInput;
import com.irrigation.application.dto.ManagementPlanOutput;
import com.irrigation.application.validation.FieldViolation;
import com.irrigation.application.validation.ValidationFailedException;
import com.irrigation.domain.exception.BusinessRuleException;
import com.irrigation.domain.exception.EntityNotFoundException;
import com.irrigation.domain.model.ManagementPlan;
import com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem;
import com.irrigation.domain.repository.CropRepository;
import com.irrigation.domain.repository.SoilProfileRepository;
import com.irrigation.support.InMemoryAreaRepository;
import com.irrigation.support.InMemoryManagementPlanRepository;
import com.irrigation.support.InMemoryRecommendationRepository;
import com.irrigation.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.irrigation.support.TestData.bd;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Testes unitários do {@link ManagementPlanService} (Req 4, 11.6), sem Spring nem Docker. */
class ManagementPlanServiceTest {

    private static final LocalDate START = LocalDate.of(2026, 1, 1);

    private InMemoryManagementPlanRepository plans;
    private InMemoryAreaRepository areas;
    private CropRepository crops;
    private SoilProfileRepository soils;
    private ManagementPlanService service;

    private UUID areaId;
    private UUID cropId;
    private UUID soilId;

    @BeforeEach
    void setUp() {
        plans = new InMemoryManagementPlanRepository();
        areas = new InMemoryAreaRepository(new InMemoryRecommendationRepository());
        crops = mock(CropRepository.class);
        soils = mock(SoilProfileRepository.class);
        service = new ManagementPlanService(plans, areas, crops, soils, TestUsers.currentUser());

        areaId = areas.save(TestData.area(), TestUsers.USER.getId()).getId();
        cropId = UUID.randomUUID();
        soilId = UUID.randomUUID();
        when(crops.existsByIdAndOwner(cropId, TestUsers.USER.getId())).thenReturn(true);
        when(soils.existsByIdAndOwner(soilId, TestUsers.USER.getId())).thenReturn(true);
    }

    private static final LocalDate FAR_END = LocalDate.of(2999, 12, 31);

    /** Plano ativo; {@code end} nulo vira uma data final distante (a data final é obrigatória). */
    private ManagementPlanInput input(LocalDate start, LocalDate end) {
        return input(start, end, true);
    }

    private ManagementPlanInput input(LocalDate start, LocalDate end, boolean active) {
        return new ManagementPlanInput(cropId, soilId, start, end == null ? FAR_END : end, bd("0.5"), bd("10"),
                bd("4"), "SPRINKLER", active);
    }

    private static List<String> fields(ValidationFailedException e) {
        return e.getViolations().stream().map(FieldViolation::field).toList();
    }

    // ------------------------------------------------------------ criação

    @Test
    void createPersistsAnActivePlan() {
        ManagementPlanOutput out = service.create(areaId, input(START, null));

        assertThat(out.areaId()).isEqualTo(areaId);
        assertThat(out.endDate()).isEqualTo(FAR_END);
        assertThat(out.active()).isTrue();
        assertThat(out.fFactor()).isEqualByComparingTo("0.5");
        assertThat(out.sprinklerRateMmPerHour()).isEqualByComparingTo("10");
        assertThat(out.minIrrigationIntervalDays()).isEqualTo(4);
        assertThat(plans.count()).isEqualTo(1);
    }

    @Test
    void createReportsEveryInvalidFieldAtOnce() {
        ManagementPlanInput in = new ManagementPlanInput(null, null, null, java.time.LocalDate.of(2999, 12, 31), null, null, null, "SPRINKLER", true);

        assertThatThrownBy(() -> service.create(areaId, in))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactlyInAnyOrder(
                                "cropId", "soilProfileId", "startDate", "fFactor", "sprinklerRateMmPerHour",
                                "minIrrigationIntervalDays"));
        assertThat(plans.count()).isZero();
    }

    @Test
    void createRequiresEndDateAndActiveFlag() {
        ManagementPlanInput in = new ManagementPlanInput(cropId, soilId, START, null, bd("0.5"), bd("10"), bd("4"),
                "SPRINKLER", null);

        assertThatThrownBy(() -> service.create(areaId, in))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactlyInAnyOrder("endDate", "active"));
        assertThat(plans.count()).isZero();
    }

    @Test
    void createRejectsOutOfRangeFactorZeroRateAndTrAboveTen() {
        ManagementPlanInput in = new ManagementPlanInput(cropId, soilId, START, java.time.LocalDate.of(2999, 12, 31), bd("1.5"), bd("0"), bd("11"), "SPRINKLER", true);

        assertThatThrownBy(() -> service.create(areaId, in))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactlyInAnyOrder("fFactor", "sprinklerRateMmPerHour",
                                "minIrrigationIntervalDays"));
    }

    @Test
    void createRejectsMissingZeroFractionalAndHugeTr() {
        for (java.math.BigDecimal invalid : new java.math.BigDecimal[]{null, bd("0"), bd("2.5"), bd("1E+400")}) {
            ManagementPlanInput in = new ManagementPlanInput(cropId, soilId, START, java.time.LocalDate.of(2999, 12, 31), bd("0.5"), bd("10"), invalid, "SPRINKLER", true);

            assertThatThrownBy(() -> service.create(areaId, in))
                    .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                            assertThat(fields(e)).containsExactly("minIrrigationIntervalDays"));
        }
        assertThat(plans.count()).isZero();
    }

    @Test
    void createAcceptsTrBoundariesAndZeroFractionDecimal() {
        for (String valid : new String[]{"1", "10", "4.0"}) {
            UUID otherArea = areas.save(TestData.area(), TestUsers.USER.getId()).getId();
            ManagementPlanOutput out = service.create(otherArea,
                    new ManagementPlanInput(cropId, soilId, START, java.time.LocalDate.of(2999, 12, 31), bd("0.5"), bd("10"), bd(valid), "SPRINKLER", true));

            assertThat(out.minIrrigationIntervalDays()).isEqualTo(new java.math.BigDecimal(valid).intValue());
        }
    }

    @Test
    void createRejectsEndDateBeforeStartDate() {
        assertThatThrownBy(() -> service.create(areaId, input(START, START.minusDays(1))))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactly("endDate"));
    }

    @Test
    void createAcceptsEndDateEqualToStartDate() {
        ManagementPlanOutput out = service.create(areaId, input(START, START));

        assertThat(out.endDate()).isEqualTo(START);
    }

    @Test
    void createWithUnknownAreaIs404() {
        assertThatThrownBy(() -> service.create(UUID.randomUUID(), input(START, null)))
                .isInstanceOf(EntityNotFoundException.class)
                .hasMessageContaining("Área");
        assertThat(plans.count()).isZero();
    }

    @Test
    void createWithUnknownCropIs404() {
        ManagementPlanInput in = new ManagementPlanInput(UUID.randomUUID(), soilId, START, java.time.LocalDate.of(2999, 12, 31), bd("0.5"), bd("10"), bd("4"), "SPRINKLER", true);

        assertThatThrownBy(() -> service.create(areaId, in))
                .isInstanceOf(EntityNotFoundException.class)
                .hasMessageContaining("Cultura");
        assertThat(plans.count()).isZero();
    }

    @Test
    void createWithUnknownSoilIs404() {
        ManagementPlanInput in = new ManagementPlanInput(cropId, UUID.randomUUID(), START, java.time.LocalDate.of(2999, 12, 31), bd("0.5"), bd("10"), bd("4"), "SPRINKLER", true);

        assertThatThrownBy(() -> service.create(areaId, in))
                .isInstanceOf(EntityNotFoundException.class)
                .hasMessageContaining("Solo");
        assertThat(plans.count()).isZero();
    }

    @Test
    void validationErrorWinsOverMissingArea() {
        ManagementPlanInput in = new ManagementPlanInput(cropId, soilId, START, java.time.LocalDate.of(2999, 12, 31), null, bd("10"), bd("4"), "SPRINKLER", true);

        assertThatThrownBy(() -> service.create(UUID.randomUUID(), in))
                .isInstanceOf(ValidationFailedException.class);
    }

    @Test
    void missingResourceWinsOverBusinessRule() {
        service.create(areaId, input(START, null));
        ManagementPlanInput in = new ManagementPlanInput(UUID.randomUUID(), soilId, START.plusDays(10), java.time.LocalDate.of(2999, 12, 31),
                bd("0.5"), bd("10"), bd("4"), "SPRINKLER", true);

        assertThatThrownBy(() -> service.create(areaId, in)).isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void secondActivePlanIs422() {
        ManagementPlanOutput first = service.create(areaId, input(START, null));

        assertThatThrownBy(() -> service.create(areaId, input(START.plusDays(30), null)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("ativo")
                .hasMessageContaining(first.id().toString());
        assertThat(plans.count()).isEqualTo(1);
    }

    @Test
    void overlappingInactivePlanIsAccepted() {
        service.create(areaId, input(START, LocalDate.of(2026, 3, 31)));

        ManagementPlanOutput out = service.create(areaId, input(LocalDate.of(2026, 3, 31), null, false));

        assertThat(out.active()).isFalse();
        assertThat(plans.count()).isEqualTo(2);
    }

    @Test
    void inactivePlanOverlappingTheActiveOneIsAccepted() {
        service.create(areaId, input(START, null));

        service.create(areaId, input(START.minusDays(10), START.plusDays(5), false));

        assertThat(plans.count()).isEqualTo(2);
    }

    @Test
    void activeFlagIsIndependentOfTheEndDate() {
        ManagementPlanOutput past = service.create(areaId, input(START, START.plusDays(1)));

        assertThat(past.active()).isTrue();
        assertThat(service.getById(areaId, past.id()).active()).isTrue();
    }

    @Test
    void secondInactivePlanIsAlwaysAccepted() {
        service.create(areaId, input(START, null));

        service.create(areaId, input(START.minusYears(1), START.minusDays(1), false));
        service.create(areaId, input(START.minusYears(2), START.minusYears(1).minusDays(1), false));

        assertThat(plans.count()).isEqualTo(3);
    }
    // ---------------------------------------------------------- atualização

    private ManagementPlanOutput createActive() {
        return service.create(areaId, input(START, null));
    }

    @Test
    void updateChangesFactorAndRateWithoutChangingRecordedBalances() {
        ManagementPlanOutput plan = createActive();
        plans.registerBalance(plan.id(), START.plusDays(6));

        ManagementPlanOutput out = service.update(areaId, plan.id(),
                new ManagementPlanInput(null, null, null, java.time.LocalDate.of(2999, 12, 31), bd("0.7"), bd("15"), bd("7"), "SPRINKLER", true));

        assertThat(out.minIrrigationIntervalDays()).isEqualTo(7);
        assertThat(out.fFactor()).isEqualByComparingTo("0.7");
        assertThat(out.sprinklerRateMmPerHour()).isEqualByComparingTo("15");
        assertThat(out.cropId()).isEqualTo(cropId);
        assertThat(out.soilProfileId()).isEqualTo(soilId);
        assertThat(plans.hasBalances(plan.id())).isTrue();
        assertThat(plans.lastCalculatedDate(plan.id())).contains(START.plusDays(6));
    }

    @Test
    void updateWithInvalidFieldsIs400AndKeepsThePlan() {
        ManagementPlanOutput plan = createActive();

        assertThatThrownBy(() -> service.update(areaId, plan.id(),
                new ManagementPlanInput(null, null, null, java.time.LocalDate.of(2999, 12, 31), null, bd("501"), bd("2.5"), "SPRINKLER", true)))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactlyInAnyOrder("fFactor", "sprinklerRateMmPerHour",
                                "minIrrigationIntervalDays"));
        assertThat(plans.findById(plan.id()).orElseThrow().getAvailabilityFactor().value()).isEqualByComparingTo("0.5");
    }

    @Test
    void updateWithInvalidTrIs400AndKeepsTheStoredTr() {
        ManagementPlanOutput plan = createActive();

        assertThatThrownBy(() -> service.update(areaId, plan.id(),
                new ManagementPlanInput(null, null, null, java.time.LocalDate.of(2999, 12, 31), bd("0.5"), bd("10"), null, "SPRINKLER", true)))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactly("minIrrigationIntervalDays"));
        assertThat(plans.findById(plan.id()).orElseThrow().getMinIrrigationInterval().value()).isEqualTo(4);
    }

    @Test
    void updateWithUnknownAreaIs404() {
        ManagementPlanOutput plan = createActive();

        assertThatThrownBy(() -> service.update(UUID.randomUUID(), plan.id(), input(START, null)))
                .isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void updateWithUnknownPlanOrPlanOfAnotherAreaIs404() {
        ManagementPlanOutput plan = createActive();
        UUID otherArea = areas.save(TestData.area(), TestUsers.USER.getId()).getId();

        assertThatThrownBy(() -> service.update(areaId, UUID.randomUUID(), input(null, null)))
                .isInstanceOf(EntityNotFoundException.class);
        assertThatThrownBy(() -> service.update(otherArea, plan.id(), input(null, null)))
                .isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void updateWithUnknownNewCropOrSoilIs404() {
        ManagementPlanOutput plan = createActive();

        assertThatThrownBy(() -> service.update(areaId, plan.id(),
                new ManagementPlanInput(UUID.randomUUID(), null, null, java.time.LocalDate.of(2999, 12, 31), bd("0.5"), bd("10"), bd("4"), "SPRINKLER", true)))
                .isInstanceOf(EntityNotFoundException.class).hasMessageContaining("Cultura");
        assertThatThrownBy(() -> service.update(areaId, plan.id(),
                new ManagementPlanInput(null, UUID.randomUUID(), null, java.time.LocalDate.of(2999, 12, 31), bd("0.5"), bd("10"), bd("4"), "SPRINKLER", true)))
                .isInstanceOf(EntityNotFoundException.class).hasMessageContaining("Solo");
    }

    @Test
    void changingCropOrSoilWithBalancesIs422() {
        ManagementPlanOutput plan = createActive();
        plans.registerBalance(plan.id(), START);
        UUID newCrop = UUID.randomUUID();
        UUID newSoil = UUID.randomUUID();
        when(crops.existsByIdAndOwner(newCrop, TestUsers.USER.getId())).thenReturn(true);
        when(soils.existsByIdAndOwner(newSoil, TestUsers.USER.getId())).thenReturn(true);

        assertThatThrownBy(() -> service.update(areaId, plan.id(),
                new ManagementPlanInput(newCrop, null, null, java.time.LocalDate.of(2999, 12, 31), bd("0.5"), bd("10"), bd("4"), "SPRINKLER", true)))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("balanços");
        assertThatThrownBy(() -> service.update(areaId, plan.id(),
                new ManagementPlanInput(null, newSoil, null, java.time.LocalDate.of(2999, 12, 31), bd("0.5"), bd("10"), bd("4"), "SPRINKLER", true)))
                .isInstanceOf(BusinessRuleException.class);
        ManagementPlan stored = plans.findById(plan.id()).orElseThrow();
        assertThat(stored.getCropId()).isEqualTo(cropId);
        assertThat(stored.getSoilProfileId()).isEqualTo(soilId);
    }

    @Test
    void changingCropAndSoilWithoutBalancesIsAccepted() {
        ManagementPlanOutput plan = createActive();
        UUID newCrop = UUID.randomUUID();
        UUID newSoil = UUID.randomUUID();
        when(crops.existsByIdAndOwner(newCrop, TestUsers.USER.getId())).thenReturn(true);
        when(soils.existsByIdAndOwner(newSoil, TestUsers.USER.getId())).thenReturn(true);

        ManagementPlanOutput out = service.update(areaId, plan.id(),
                new ManagementPlanInput(newCrop, newSoil, null, java.time.LocalDate.of(2999, 12, 31), bd("0.5"), bd("10"), bd("4"), "SPRINKLER", true));

        assertThat(out.cropId()).isEqualTo(newCrop);
        assertThat(out.soilProfileId()).isEqualTo(newSoil);
    }

    @Test
    void repeatingTheSameCropAndSoilWithBalancesIsAccepted() {
        ManagementPlanOutput plan = createActive();
        plans.registerBalance(plan.id(), START);

        ManagementPlanOutput out = service.update(areaId, plan.id(),
                new ManagementPlanInput(cropId, soilId, START, java.time.LocalDate.of(2999, 12, 31), bd("0.6"), bd("10"), bd("4"), "SPRINKLER", true));

        assertThat(out.fFactor()).isEqualByComparingTo("0.6");
    }

    @Test
    void startDateCannotBeChanged() {
        ManagementPlanOutput plan = createActive();

        assertThatThrownBy(() -> service.update(areaId, plan.id(), input(START.plusDays(1), null)))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("início");
    }

    @Test
    void endDateBeforeStartDateOnUpdateIs400() {
        ManagementPlanOutput plan = createActive();

        assertThatThrownBy(() -> service.update(areaId, plan.id(), input(null, START.minusDays(1))))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactly("endDate"));
    }

    @Test
    void endDateBeforeLastCalculatedDayIs422() {
        ManagementPlanOutput plan = createActive();
        LocalDate last = START.plusDays(9);
        plans.registerBalance(plan.id(), last);

        assertThatThrownBy(() -> service.update(areaId, plan.id(), input(null, last.minusDays(1))))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("último dia calculado");
        assertThat(plans.findById(plan.id()).orElseThrow().isActive()).isTrue();
    }

    @Test
    void endDateEqualToLastCalculatedDayIsAccepted() {
        ManagementPlanOutput plan = createActive();
        LocalDate last = START.plusDays(9);
        plans.registerBalance(plan.id(), last);

        ManagementPlanOutput out = service.update(areaId, plan.id(), input(null, last));

        assertThat(out.endDate()).isEqualTo(last);
    }

    @Test
    void endDateAfterLastCalculatedDayIsAccepted() {
        ManagementPlanOutput plan = createActive();
        plans.registerBalance(plan.id(), START.plusDays(9));

        ManagementPlanOutput out = service.update(areaId, plan.id(), input(null, START.plusDays(20)));

        assertThat(out.endDate()).isEqualTo(START.plusDays(20));
    }

    @Test
    void deactivatingThePlanLetsAnotherPlanBeActivated() {
        ManagementPlanOutput plan = createActive();

        ManagementPlanOutput off = service.update(areaId, plan.id(), input(null, LocalDate.of(2026, 3, 31), false));
        service.create(areaId, input(LocalDate.of(2026, 4, 1), null));

        assertThat(off.active()).isFalse();
        assertThat(plans.count()).isEqualTo(2);
    }

    @Test
    void activatingAPlanWhileAnotherIsActiveIs422() {
        ManagementPlanOutput first = service.create(areaId, input(START, LocalDate.of(2026, 3, 31), false));
        ManagementPlanOutput second = service.create(areaId, input(LocalDate.of(2026, 4, 1), null));

        assertThatThrownBy(() -> service.update(areaId, first.id(), input(null, null, true)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining(second.id().toString());
        assertThat(plans.findById(first.id()).orElseThrow().isActive()).isFalse();
    }

    @Test
    void updatingTheActivePlanKeepingItActiveIsAccepted() {
        ManagementPlanOutput plan = createActive();

        ManagementPlanOutput out = service.update(areaId, plan.id(), input(null, START.plusDays(60), true));

        assertThat(out.active()).isTrue();
        assertThat(out.endDate()).isEqualTo(START.plusDays(60));
    }

    @Test
    void extendingEndDateIntoAnotherPlanIsAccepted() {
        ManagementPlanOutput first = service.create(areaId, input(START, LocalDate.of(2026, 3, 31), false));
        service.create(areaId, input(LocalDate.of(2026, 4, 1), null));

        ManagementPlanOutput out = service.update(areaId, first.id(),
                input(null, LocalDate.of(2026, 4, 10), false));

        assertThat(out.endDate()).isEqualTo(LocalDate.of(2026, 4, 10));
    }

    @Test
    void updateRequiresEndDateAndActiveFlag() {
        ManagementPlanOutput plan = createActive();
        ManagementPlanInput in = new ManagementPlanInput(null, null, null, null, bd("0.5"), bd("10"), bd("4"),
                "SPRINKLER", null);

        assertThatThrownBy(() -> service.update(areaId, plan.id(), in))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactlyInAnyOrder("endDate", "active"));
    }
    // ------------------------------------------------- sistema de irrigação

    private ManagementPlanInput inputWithSystem(java.math.BigDecimal tr, String system) {
        return new ManagementPlanInput(cropId, soilId, START, java.time.LocalDate.of(2999, 12, 31), bd("0.5"), bd("10"), tr, system, true);
    }

    @Test
    void createStoresAndReturnsTheIrrigationSystem() {
        UUID otherArea = areas.save(TestData.area(), TestUsers.USER.getId()).getId();

        ManagementPlanOutput pivot = service.create(areaId, inputWithSystem(bd("4"), "CENTER_PIVOT"));
        ManagementPlanOutput sprinkler = service.create(otherArea, inputWithSystem(bd("4"), "SPRINKLER"));

        assertThat(pivot.irrigationSystem()).isEqualTo(ManagementPlanIrrigationSystem.CENTER_PIVOT);
        assertThat(plans.findById(pivot.id()).orElseThrow().getIrrigationSystem())
                .isEqualTo(ManagementPlanIrrigationSystem.CENTER_PIVOT);
        assertThat(sprinkler.irrigationSystem()).isEqualTo(ManagementPlanIrrigationSystem.SPRINKLER);
    }

    @Test
    void createRejectsMissingOrInvalidIrrigationSystem() {
        for (String invalid : new String[]{null, "DRIP", "sprinkler", ""}) {
            assertThatThrownBy(() -> service.create(areaId, inputWithSystem(bd("4"), invalid)))
                    .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                            assertThat(fields(e)).containsExactly("irrigationSystem"));
        }
        assertThat(plans.count()).isZero();
    }

    @Test
    void createAccumulatesIrrigationSystemViolationWithMissingTr() {
        assertThatThrownBy(() -> service.create(areaId, inputWithSystem(null, "DRIP")))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactlyInAnyOrder("minIrrigationIntervalDays", "irrigationSystem"));
        assertThat(plans.count()).isZero();
    }

    @Test
    void updateChangesTheIrrigationSystemBothWays() {
        ManagementPlanOutput plan = createActive();

        ManagementPlanOutput pivot = service.update(areaId, plan.id(), inputWithSystem(bd("4"), "CENTER_PIVOT"));
        assertThat(pivot.irrigationSystem()).isEqualTo(ManagementPlanIrrigationSystem.CENTER_PIVOT);

        ManagementPlanOutput back = service.update(areaId, plan.id(), inputWithSystem(bd("4"), "SPRINKLER"));
        assertThat(back.irrigationSystem()).isEqualTo(ManagementPlanIrrigationSystem.SPRINKLER);
    }

    @Test
    void updateRejectsMissingOrInvalidIrrigationSystemAndKeepsThePlan() {
        ManagementPlanOutput plan = createActive();

        for (String invalid : new String[]{null, "DRIP"}) {
            assertThatThrownBy(() -> service.update(areaId, plan.id(), inputWithSystem(bd("4"), invalid)))
                    .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                            assertThat(fields(e)).containsExactly("irrigationSystem"));
        }
        assertThat(plans.findById(plan.id()).orElseThrow().getIrrigationSystem())
                .isEqualTo(ManagementPlanIrrigationSystem.SPRINKLER);
    }

    @Test
    void updateAccumulatesIrrigationSystemViolationWithMissingTr() {
        ManagementPlanOutput plan = createActive();

        assertThatThrownBy(() -> service.update(areaId, plan.id(), inputWithSystem(null, "DRIP")))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactlyInAnyOrder("minIrrigationIntervalDays", "irrigationSystem"));
    }

    @Test
    void changingTheIrrigationSystemWithBalancesIsNotRefused() {
        ManagementPlanOutput plan = createActive();
        plans.registerBalance(plan.id(), START.plusDays(3));

        ManagementPlanOutput out = service.update(areaId, plan.id(), inputWithSystem(bd("4"), "CENTER_PIVOT"));

        assertThat(out.irrigationSystem()).isEqualTo(ManagementPlanIrrigationSystem.CENTER_PIVOT);
        assertThat(plans.hasBalances(plan.id())).isTrue();
    }

    @Test
    void changingCropAndSoilWithBalancesIsStillRefusedWhenTheSystemChangesToo() {
        ManagementPlanOutput plan = createActive();
        plans.registerBalance(plan.id(), START);
        UUID newCrop = UUID.randomUUID();
        UUID newSoil = UUID.randomUUID();
        when(crops.existsByIdAndOwner(newCrop, TestUsers.USER.getId())).thenReturn(true);
        when(soils.existsByIdAndOwner(newSoil, TestUsers.USER.getId())).thenReturn(true);

        assertThatThrownBy(() -> service.update(areaId, plan.id(),
                new ManagementPlanInput(newCrop, null, null, java.time.LocalDate.of(2999, 12, 31), bd("0.5"), bd("10"), bd("4"), "CENTER_PIVOT", true)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.update(areaId, plan.id(),
                new ManagementPlanInput(null, newSoil, null, java.time.LocalDate.of(2999, 12, 31), bd("0.5"), bd("10"), bd("4"), "CENTER_PIVOT", true)))
                .isInstanceOf(BusinessRuleException.class);
        ManagementPlan stored = plans.findById(plan.id()).orElseThrow();
        assertThat(stored.getCropId()).isEqualTo(cropId);
        assertThat(stored.getSoilProfileId()).isEqualTo(soilId);
        assertThat(stored.getIrrigationSystem()).isEqualTo(ManagementPlanIrrigationSystem.SPRINKLER);
    }

    // -------------------------------------------------------------- consulta

    @Test
    void listByAreaReturnsPlansByStartDateDescending() {
        ManagementPlanOutput oldest = service.create(areaId, input(START, LocalDate.of(2026, 3, 31), false));
        ManagementPlanOutput active = service.create(areaId, input(LocalDate.of(2026, 7, 1), null));
        ManagementPlanOutput middle = service.create(areaId, input(LocalDate.of(2026, 4, 1), LocalDate.of(2026, 6, 30), false));

        assertThat(service.listByArea(areaId)).extracting(ManagementPlanOutput::id)
                .containsExactly(active.id(), middle.id(), oldest.id());
    }

    @Test
    void listByAreaWithoutPlansIsEmpty() {
        assertThat(service.listByArea(areaId)).isEmpty();
    }

    @Test
    void listByUnknownAreaIs404() {
        assertThatThrownBy(() -> service.listByArea(UUID.randomUUID()))
                .isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void listByAreaDoesNotReturnPlansOfOtherAreas() {
        createActive();
        UUID otherArea = areas.save(TestData.area(), TestUsers.USER.getId()).getId();

        assertThat(service.listByArea(otherArea)).isEmpty();
    }
}
