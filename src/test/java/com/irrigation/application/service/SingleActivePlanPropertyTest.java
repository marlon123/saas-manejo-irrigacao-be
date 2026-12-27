package com.irrigation.application.service;

import static org.mockito.ArgumentMatchers.eq;

import com.irrigation.support.TestUsers;

import com.irrigation.application.dto.ManagementPlanInput;
import com.irrigation.application.dto.ManagementPlanOutput;
import com.irrigation.domain.exception.BusinessRuleException;
import com.irrigation.domain.repository.CropRepository;
import com.irrigation.domain.repository.SoilProfileRepository;
import com.irrigation.support.InMemoryAreaRepository;
import com.irrigation.support.InMemoryManagementPlanRepository;
import com.irrigation.support.InMemoryRecommendationRepository;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static com.irrigation.support.TestData.area;
import static com.irrigation.support.TestData.bd;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Propriedade 23: no máximo um plano ativo por área (flag {@code active}).
 *
 * <p>Sequências arbitrárias de criações e atualizações de planos para várias áreas nunca deixam mais de um plano
 * com {@code active = true} por área. Períodos podem se sobrepor. Operações recusadas lançam
 * {@link BusinessRuleException} e não alteram os planos da área, e só são recusadas quando pedem a ativação
 * de um plano enquanto outro está ativo. A consulta vem em ordem decrescente de início.
 *
 * <p>Cultura e solo são stubs que aceitam qualquer identificador: o foco aqui é a regra da flag.
 *
 * <p>**Validates: Requirements 4.3 a 4.6 (spec water-balance-plan-chain-independence)**
 */
class SingleActivePlanPropertyTest {

    private static final LocalDate BASE = LocalDate.of(2026, 1, 1);
    private static final int AREAS = 3;

    /** Operação sobre a área de índice {@code area}. */
    private sealed interface Op permits Create, Update {
    }

    private record Create(int area, int startDay, int durationDays, boolean active) implements Op {
    }

    /** Atualiza o plano de índice {@code pick} da área, com nova data final e flag. */
    private record Update(int area, int pick, int endOffsetDays, boolean active) implements Op {
    }

    private static final class Fixture {
        final InMemoryManagementPlanRepository plans = new InMemoryManagementPlanRepository();
        final InMemoryAreaRepository areas = new InMemoryAreaRepository(new InMemoryRecommendationRepository());
        final List<UUID> areaIds = new ArrayList<>();
        final UUID cropId = UUID.randomUUID();
        final UUID soilId = UUID.randomUUID();
        final ManagementPlanService service;

        Fixture() {
            for (int i = 0; i < AREAS; i++) {
                UUID id = UUID.randomUUID();
                areas.save(area(id, "Talhão " + i, "10.50"), TestUsers.USER.getId());
                areaIds.add(id);
            }
            CropRepository crops = mock(CropRepository.class);
            SoilProfileRepository soils = mock(SoilProfileRepository.class);
            when(crops.existsByIdAndOwner(any(), eq(TestUsers.USER.getId()))).thenReturn(true);
            when(soils.existsByIdAndOwner(any(), eq(TestUsers.USER.getId()))).thenReturn(true);
            service = new ManagementPlanService(plans, areas, crops, soils, TestUsers.currentUser());
        }

        ManagementPlanInput input(int startDay, LocalDate end, boolean active) {
            return new ManagementPlanInput(cropId, soilId, BASE.plusDays(startDay), end, bd("0.5"), bd("10"),
                    bd("4"), "SPRINKLER", active);
        }
    }

    @Provide
    Arbitrary<List<Op>> operations() {
        Arbitrary<Op> create = Arbitraries.integers().between(0, AREAS - 1).flatMap(area ->
                Arbitraries.integers().between(0, 120).flatMap(start ->
                        Arbitraries.integers().between(0, 40).flatMap(duration ->
                                Arbitraries.of(true, false)
                                        .map(active -> (Op) new Create(area, start, duration, active)))));
        Arbitrary<Op> update = Arbitraries.integers().between(0, AREAS - 1).flatMap(area ->
                Arbitraries.integers().between(0, 5).flatMap(pick ->
                        Arbitraries.integers().between(0, 160).flatMap(end ->
                                Arbitraries.of(true, false)
                                        .map(active -> (Op) new Update(area, pick, end, active)))));
        return Arbitraries.oneOf(create, update).list().ofMinSize(1).ofMaxSize(25);
    }

    // Feature: water-balance-plan-chain-independence, Property 23: Um plano ativo por área
    @Property(tries = 200)
    void arbitrarySequencesKeepAtMostOneActivePlanPerArea(@ForAll("operations") List<Op> ops) {
        Fixture f = new Fixture();

        for (Op op : ops) {
            UUID areaId = f.areaIds.get(op instanceof Create c ? c.area() : ((Update) op).area());
            List<ManagementPlanOutput> before = f.service.listByArea(areaId);

            try {
                apply(f, areaId, before, op);
            } catch (BusinessRuleException refused) {
                // recusa por regra de negócio (422): nada pode ter mudado na área
                assertThat(f.service.listByArea(areaId)).isEqualTo(before);
            }

            for (UUID id : f.areaIds) {
                assertInvariants(f.service.listByArea(id));
            }
        }
    }

    // Feature: water-balance-plan-chain-independence, Property 23: Um plano ativo por área
    @Property(tries = 100)
    void secondActiveCreationIsRefusedAndExistingActivePlanIsUnchanged(
            @ForAll("startDays") int firstStart,
            @ForAll("startDays") int secondStart,
            @ForAll("startDays") int otherAreaStart) {
        Fixture f = new Fixture();
        UUID areaId = f.areaIds.get(0);
        UUID otherAreaId = f.areaIds.get(1);

        ManagementPlanOutput active = f.service.create(areaId, f.input(firstStart, BASE.plusDays(200), true));
        List<ManagementPlanOutput> before = f.service.listByArea(areaId);

        // mesmo com períodos sobrepostos ou iguais, o segundo ativo é recusado
        assertThatThrownBy(() -> f.service.create(areaId, f.input(secondStart, BASE.plusDays(200), true)))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(f.service.listByArea(areaId)).isEqualTo(before).containsExactly(active);

        // um plano inativo, com período sobreposto, é aceito
        ManagementPlanOutput inactive = f.service.create(areaId, f.input(secondStart, BASE.plusDays(200), false));
        assertThat(inactive.active()).isFalse();
        assertThat(f.service.listByArea(areaId)).hasSize(2);

        // outra área continua aceitando o seu próprio plano ativo
        ManagementPlanOutput other = f.service.create(otherAreaId, f.input(otherAreaStart, BASE.plusDays(200), true));
        assertThat(f.service.listByArea(otherAreaId)).containsExactly(other);
    }

    @Provide
    Arbitrary<Integer> startDays() {
        return Arbitraries.integers().between(0, 120);
    }

    private static void apply(Fixture f, UUID areaId, List<ManagementPlanOutput> current, Op op) {
        if (op instanceof Create c) {
            LocalDate end = BASE.plusDays(c.startDay() + (long) c.durationDays());
            ManagementPlanOutput created = f.service.create(areaId, f.input(c.startDay(), end, c.active()));
            assertThat(created.areaId()).isEqualTo(areaId);
            assertThat(created.active()).isEqualTo(c.active());
        } else if (op instanceof Update u && !current.isEmpty()) {
            ManagementPlanOutput target = current.get(u.pick() % current.size());
            LocalDate end = BASE.plusDays(u.endOffsetDays());
            if (end.isBefore(target.startDate())) {
                end = target.startDate();
            }
            f.service.update(areaId, target.id(), f.input((int) java.time.temporal.ChronoUnit.DAYS.between(BASE, target.startDate()), end, u.active()));
        }
    }

    private static void assertInvariants(List<ManagementPlanOutput> plans) {
        // no máximo um plano ativo
        assertThat(plans.stream().filter(ManagementPlanOutput::active).count()).isLessThanOrEqualTo(1);

        // consulta em ordem decrescente de início
        assertThat(plans).isSortedAccordingTo(Comparator.comparing(ManagementPlanOutput::startDate).reversed());

        // data final sempre presente
        assertThat(plans).allSatisfy(p -> assertThat(p.endDate()).isNotNull());
    }
}