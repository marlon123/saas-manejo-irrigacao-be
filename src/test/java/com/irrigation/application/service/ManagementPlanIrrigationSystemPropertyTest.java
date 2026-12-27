package com.irrigation.application.service;

import static org.mockito.ArgumentMatchers.eq;

import com.irrigation.support.TestUsers;

import com.irrigation.application.dto.ManagementPlanInput;
import com.irrigation.application.dto.ManagementPlanOutput;
import com.irrigation.application.validation.FieldViolation;
import com.irrigation.application.validation.ValidationFailedException;
import com.irrigation.domain.model.ManagementPlan;
import com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem;
import com.irrigation.domain.repository.CropRepository;
import com.irrigation.domain.repository.SoilProfileRepository;
import com.irrigation.support.InMemoryAreaRepository;
import com.irrigation.support.InMemoryManagementPlanRepository;
import com.irrigation.support.InMemoryRecommendationRepository;
import com.irrigation.support.TestData;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Propriedade 14: conversÃ£o e validaÃ§Ã£o do sistema de irrigaÃ§Ã£o do plano.
 *
 * <p>O texto Ã© aceito se e somente se for exatamente {@code SPRINKLER} ou {@code CENTER_PIVOT}. O serviÃ§o reporta a
 * violaÃ§Ã£o em {@code irrigationSystem} se e somente se o texto for invÃ¡lido, mantendo as demais violaÃ§Ãµes (F, taxa e
 * TR) na mesma resposta.
 *
 * <p>**Validates: Requirements 10.1, 10.5, 10.6, 10.10**
 */
class ManagementPlanIrrigationSystemPropertyTest {

    private static final LocalDate START = LocalDate.of(2026, 1, 1);

    private record Opt<T>(T value, boolean invalid) {
    }

    private record Case(String system, Opt<BigDecimal> f, Opt<BigDecimal> rate, Opt<BigDecimal> tr) {
        boolean systemValid() {
            return "SPRINKLER".equals(system) || "CENTER_PIVOT".equals(system);
        }

        Set<String> expected() {
            Set<String> set = new HashSet<>();
            if (!systemValid()) {
                set.add("irrigationSystem");
            }
            if (f.invalid()) {
                set.add("fFactor");
            }
            // taxa ausente só é aceita no pivô central (spec water-balance-plan-chain-independence, Req 9)
            boolean missingRateOnPivot = rate.value() == null && "CENTER_PIVOT".equals(system);
            if (rate.invalid() && !missingRateOnPivot) {
                set.add("sprinklerRateMmPerHour");
            }
            if (tr.invalid()) {
                set.add("minIrrigationIntervalDays");
            }
            return set;
        }
    }

    private static Arbitrary<Opt<BigDecimal>> decimals(List<String> valid, List<String> invalid) {
        return Arbitraries.oneOf(
                Arbitraries.of(valid).map(s -> new Opt<>(new BigDecimal(s), false)),
                Arbitraries.of(invalid).map(s -> new Opt<>(s == null ? null : new BigDecimal(s), true)));
    }

    @Provide
    Arbitrary<String> systemTexts() {
        return Arbitraries.oneOf(
                Arbitraries.of("SPRINKLER", "CENTER_PIVOT"),
                Arbitraries.of("sprinkler", "center_pivot", "Sprinkler", "Center_Pivot", " SPRINKLER", "CENTER_PIVOT ",
                        " ", "", "DRIP", "FURROW", "SURFACE", "CENTER PIVOT", "CENTER-PIVOT"),
                Arbitraries.of(com.irrigation.domain.model.enums.IrrigationSystemType.values()).map(Enum::name),
                Arbitraries.strings().ofMaxLength(15),
                Arbitraries.just((String) null));
    }

    @Provide
    Arbitrary<Case> cases() {
        return Combinators.combine(systemTexts(),
                        decimals(List.of("0.5", "1", "0.0001"), java.util.Arrays.asList(null, "0", "-0.1", "1.01")),
                        decimals(List.of("10", "500", "6.5"), java.util.Arrays.asList(null, "0", "-1", "500.01")),
                        decimals(List.of("1", "4", "10"), java.util.Arrays.asList(null, "0", "11", "1.5", "-2")))
                .as(Case::new);
    }

    private record Fixture(InMemoryManagementPlanRepository plans, InMemoryAreaRepository areas,
                           ManagementPlanService service) {
        static Fixture create() {
            InMemoryManagementPlanRepository plans = new InMemoryManagementPlanRepository();
            InMemoryAreaRepository areas = new InMemoryAreaRepository(new InMemoryRecommendationRepository());
            CropRepository crops = mock(CropRepository.class);
            SoilProfileRepository soils = mock(SoilProfileRepository.class);
            when(crops.existsByIdAndOwner(any(), eq(TestUsers.USER.getId()))).thenReturn(true);
            when(soils.existsByIdAndOwner(any(), eq(TestUsers.USER.getId()))).thenReturn(true);
            return new Fixture(plans, areas, new ManagementPlanService(plans, areas, crops, soils, TestUsers.currentUser()));
        }
    }

    private static ManagementPlanInput input(Case c) {
        return new ManagementPlanInput(UUID.randomUUID(), UUID.randomUUID(), START, java.time.LocalDate.of(2999, 12, 31),
                c.f().value(), c.rate().value(), c.tr().value(), c.system(), true);
    }

    // Feature: center-pivot-irrigation-timing, Property 14: ConversÃ£o e validaÃ§Ã£o do sistema de irrigaÃ§Ã£o do plano
    @Property(tries = 300)
    void parseAcceptsOnlyTheTwoExactNames(@ForAll("systemTexts") String text) {
        boolean valid = "SPRINKLER".equals(text) || "CENTER_PIVOT".equals(text);
        if (valid) {
            assertThat(ManagementPlanIrrigationSystem.parse(text).name()).isEqualTo(text);
        } else {
            assertThatThrownBy(() -> ManagementPlanIrrigationSystem.parse(text))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    // Feature: center-pivot-irrigation-timing, Property 14: ConversÃ£o e validaÃ§Ã£o do sistema de irrigaÃ§Ã£o do plano
    @Property(tries = 300)
    void createReportsIrrigationSystemViolationIffInvalidAlongsideOtherViolations(@ForAll("cases") Case c) {
        Fixture fx = Fixture.create();
        UUID areaId = UUID.randomUUID();
        fx.areas().save(TestData.area(areaId, "TalhÃ£o", "10.50"), TestUsers.USER.getId());
        Set<String> expected = c.expected();

        if (expected.isEmpty()) {
            ManagementPlanOutput out = fx.service().create(areaId, input(c));
            assertThat(out.irrigationSystem().name()).isEqualTo(c.system());
            assertThat(fx.plans().count()).isEqualTo(1);
            return;
        }
        assertThatThrownBy(() -> fx.service().create(areaId, input(c)))
                .isInstanceOfSatisfying(ValidationFailedException.class, e -> {
                    List<String> fields = e.getViolations().stream().map(FieldViolation::field).toList();
                    assertThat(fields).doesNotHaveDuplicates();
                    assertThat(new HashSet<>(fields)).isEqualTo(expected);
                    assertThat(fields.contains("irrigationSystem")).isEqualTo(!c.systemValid());
                });
        assertThat(fx.plans().count()).isZero();
    }

    // Feature: center-pivot-irrigation-timing, Property 14: ConversÃ£o e validaÃ§Ã£o do sistema de irrigaÃ§Ã£o do plano
    @Property(tries = 200)
    void updateReportsIrrigationSystemViolationIffInvalidAndKeepsStoredPlan(@ForAll("cases") Case c) {
        Fixture fx = Fixture.create();
        UUID areaId = UUID.randomUUID();
        fx.areas().save(TestData.area(areaId, "TalhÃ£o", "10.50"), TestUsers.USER.getId());
        ManagementPlanOutput seeded = fx.service().create(areaId,
                TestData.managementPlanInput(UUID.randomUUID(), UUID.randomUUID(), START));
        ManagementPlan before = fx.plans().findById(seeded.id()).orElseThrow();
        Set<String> expected = c.expected();

        if (expected.isEmpty()) {
            ManagementPlanOutput out = fx.service().update(areaId, seeded.id(), input(c));
            assertThat(out.irrigationSystem().name()).isEqualTo(c.system());
            return;
        }
        assertThatThrownBy(() -> fx.service().update(areaId, seeded.id(), input(c)))
                .isInstanceOfSatisfying(ValidationFailedException.class, e -> {
                    List<String> fields = e.getViolations().stream().map(FieldViolation::field).toList();
                    assertThat(fields).doesNotHaveDuplicates();
                    assertThat(new HashSet<>(fields)).isEqualTo(expected);
                });
        assertThat(fx.plans().findById(seeded.id()).orElseThrow()).isSameAs(before);
    }
}

