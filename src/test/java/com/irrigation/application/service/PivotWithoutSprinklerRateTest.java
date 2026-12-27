package com.irrigation.application.service;

import static org.mockito.ArgumentMatchers.eq;

import com.irrigation.support.TestUsers;

import com.irrigation.application.dto.ManagementPlanInput;
import com.irrigation.application.dto.ManagementPlanOutput;
import com.irrigation.application.dto.WaterBalanceOutput;
import com.irrigation.application.validation.FieldViolation;
import com.irrigation.application.validation.ValidationFailedException;
import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.domain.model.ManagementPlan;
import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import com.irrigation.domain.repository.CropRepository;
import com.irrigation.domain.repository.SoilProfileRepository;
import com.irrigation.domain.waterbalance.PivotDepthTable;
import com.irrigation.domain.waterbalance.PivotTimingCalculator;
import com.irrigation.domain.waterbalance.WaterBalanceResult;
import com.irrigation.support.InMemoryAreaRepository;
import com.irrigation.support.InMemoryManagementPlanRepository;
import com.irrigation.support.InMemoryRecommendationRepository;
import com.irrigation.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem.CENTER_PIVOT;
import static com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem.SPRINKLER;
import static com.irrigation.support.TestData.bd;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Taxa do aspersor opcional no plano de pivô central (spec water-balance-plan-chain-independence, Requisito 9):
 * domínio, POST e PUT do plano e cálculo e reprocessamento de plano de pivô sem taxa.
 */
class PivotWithoutSprinklerRateTest {

    private static final LocalDate START = LocalDate.of(2026, 1, 1);
    private static final LocalDate END = LocalDate.of(2026, 12, 31);
    private static final PivotTimingCalculator PIVOT = new PivotTimingCalculator(PivotDepthTable.standard());

    private InMemoryManagementPlanRepository plans;
    private ManagementPlanService service;
    private UUID areaId;

    @BeforeEach
    void setUp() {
        plans = new InMemoryManagementPlanRepository();
        InMemoryAreaRepository areas = new InMemoryAreaRepository(new InMemoryRecommendationRepository());
        CropRepository crops = mock(CropRepository.class);
        SoilProfileRepository soils = mock(SoilProfileRepository.class);
        when(crops.existsByIdAndOwner(any(), eq(TestUsers.USER.getId()))).thenReturn(true);
        when(soils.existsByIdAndOwner(any(), eq(TestUsers.USER.getId()))).thenReturn(true);
        service = new ManagementPlanService(plans, areas, crops, soils, TestUsers.currentUser());
        areaId = areas.save(TestData.area(), TestUsers.USER.getId()).getId();
    }

    private static ManagementPlanInput input(BigDecimal rate, String system) {
        return new ManagementPlanInput(UUID.randomUUID(), UUID.randomUUID(), START, END, bd("0.5"), rate, bd("4"),
                system, true);
    }

    private static java.util.List<String> fields(ValidationFailedException e) {
        return e.getViolations().stream().map(FieldViolation::field).toList();
    }

    // ------------------------------------------------------------ domínio

    @Test
    @DisplayName("Domínio: pivô aceita taxa nula; aspersor exige a taxa")
    void domainAcceptsNullRateOnlyOnCenterPivot() {
        UUID id = UUID.randomUUID();
        AvailabilityFactor f = new AvailabilityFactor(bd("0.5"));
        ManagementPlan pivot = new ManagementPlan(id, id, id, id, START, END, true, f, null,
                new MinIrrigationInterval(4), CENTER_PIVOT);
        assertThat(pivot.getSprinklerRate()).isNull();

        assertThatThrownBy(() -> new ManagementPlan(id, id, id, id, START, END, true, f, null,
                new MinIrrigationInterval(4), SPRINKLER))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("aspersor");
        // trocar o pivô sem taxa para aspersor sem informar a taxa é recusado e nada muda
        assertThatThrownBy(() -> pivot.updateParameters(f, null, new MinIrrigationInterval(4), SPRINKLER))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(pivot.getIrrigationSystem()).isEqualTo(CENTER_PIVOT);
        assertThatCode(() -> ManagementPlan.validateSprinklerRate(null, CENTER_PIVOT)).doesNotThrowAnyException();
        assertThatThrownBy(() -> ManagementPlan.validateSprinklerRate(null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------ POST e PUT

    @Test
    @DisplayName("POST: pivô sem taxa é aceito e devolve taxa nula; pivô com taxa grava o valor")
    void createCenterPivotWithAndWithoutRate() {
        ManagementPlanOutput without = service.create(areaId, input(null, "CENTER_PIVOT"));
        assertThat(without.sprinklerRateMmPerHour()).isNull();
        assertThat(plans.findById(without.id()).orElseThrow().getSprinklerRate()).isNull();

        service.update(areaId, without.id(), new ManagementPlanInput(null, null, null, END, bd("0.5"), bd("6"),
                bd("4"), "CENTER_PIVOT", false));
        ManagementPlanOutput with = service.create(areaId, input(bd("6"), "CENTER_PIVOT"));
        assertThat(with.sprinklerRateMmPerHour()).isEqualByComparingTo("6");
    }

    @Test
    @DisplayName("POST: aspersor sem taxa é 400 em sprinklerRateMmPerHour; sistema inválido continua exigindo a taxa")
    void createSprinklerWithoutRateIs400() {
        assertThatThrownBy(() -> service.create(areaId, input(null, "SPRINKLER")))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactly("sprinklerRateMmPerHour"));
        assertThatThrownBy(() -> service.create(areaId, input(null, "DRIP")))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactlyInAnyOrder("irrigationSystem", "sprinklerRateMmPerHour"));
        assertThatThrownBy(() -> service.create(areaId, input(null, null)))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactlyInAnyOrder("irrigationSystem", "sprinklerRateMmPerHour"));
        // taxa informada e fora da faixa continua 400 também no pivô
        assertThatThrownBy(() -> service.create(areaId, input(bd("0"), "CENTER_PIVOT")))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactly("sprinklerRateMmPerHour"));
        assertThat(plans.count()).isZero();
    }

    @Test
    @DisplayName("PUT: pivô sem taxa zera a taxa; trocar para aspersor sem taxa é 400 e mantém o plano")
    void updateRules() {
        ManagementPlanOutput plan = service.create(areaId, input(bd("6"), "CENTER_PIVOT"));

        ManagementPlanOutput cleared = service.update(areaId, plan.id(), input(null, "CENTER_PIVOT"));
        assertThat(cleared.sprinklerRateMmPerHour()).isNull();

        assertThatThrownBy(() -> service.update(areaId, plan.id(), input(null, "SPRINKLER")))
                .isInstanceOfSatisfying(ValidationFailedException.class, e ->
                        assertThat(fields(e)).containsExactly("sprinklerRateMmPerHour"));
        assertThat(plans.findById(plan.id()).orElseThrow().getIrrigationSystem()).isEqualTo(CENTER_PIVOT);

        ManagementPlanOutput sprinkler = service.update(areaId, plan.id(), input(bd("5"), "SPRINKLER"));
        assertThat(sprinkler.sprinklerRateMmPerHour()).isEqualByComparingTo("5");
    }

    // ------------------------------------------------------------ cálculo e reprocessamento

    @Test
    @DisplayName("Cálculo e reprocessamento de pivô sem taxa: tempo de volta da tabela e taxa nula no balanço")
    void centerPivotWithoutRateUsesTheLapTime() {
        WaterBalanceServiceHarness pivot = WaterBalanceServiceHarness.scenarioA(7, CENTER_PIVOT);
        pivot.plan.updateParameters(pivot.plan.getAvailabilityFactor(), null, pivot.plan.getMinIrrigationInterval(),
                CENTER_PIVOT);
        WaterBalanceServiceHarness withRate = WaterBalanceServiceHarness.scenarioA(7, CENTER_PIVOT);
        pivot.calculateDays(7);
        withRate.calculateDays(7);

        boolean anyRecommended = false;
        for (int day = 1; day <= 7; day++) {
            DailyWaterBalance b = pivot.current(day);
            WaterBalanceResult r = b.result();
            assertThat(b.inputs().sprinklerRate()).isNull();
            // a taxa não muda nenhum resultado do pivô
            assertThat(r).isEqualTo(withRate.current(day).result());
            if (r.recommended()) {
                anyRecommended = true;
                assertThat(r.pivotTiming()).isEqualTo(PIVOT.select(r.waterDeficit()));
                assertThat(r.operatingTimeHours()).isEqualByComparingTo(r.pivotTiming().lapTimeHours());
            } else {
                assertThat(r.operatingTimeHours()).isEqualByComparingTo("0");
            }
        }
        assertThat(anyRecommended).isTrue();
        WaterBalanceOutput out = WaterBalanceOutput.from(pivot.current(3));
        assertThat(out.inputs().sprinklerRateMmPerHour()).isNull();

        pivot.reprocessFrom(1);
        for (int day = 1; day <= 7; day++) {
            assertThat(pivot.current(day).revision()).isEqualTo(2);
            assertThat(pivot.current(day).inputs().sprinklerRate()).isNull();
            assertThat(pivot.current(day).result()).isEqualTo(withRate.current(day).result());
        }
    }

    @Test
    @DisplayName("Valor do tempo no aspersor continua DH ÷ taxa")
    void sprinklerStillDividesByTheRate() {
        WaterBalanceServiceHarness h = WaterBalanceServiceHarness.scenarioA(3, SPRINKLER);
        h.calculateDays(3);
        WaterBalanceResult r = h.current(3).result();
        assertThat(r.recommended()).isTrue();
        assertThat(r.operatingTimeHours()).isEqualByComparingTo(r.waterDeficit()
                .divide(new SprinklerRate(bd("6")).value(), 10, java.math.RoundingMode.HALF_EVEN));
    }
}
