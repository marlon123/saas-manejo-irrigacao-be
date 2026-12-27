package com.irrigation.application.service;

import com.irrigation.support.TestUsers;

import static org.assertj.core.api.Assertions.assertThat;

import com.irrigation.domain.model.Area;
import com.irrigation.domain.model.enums.IrrigationSystemType;
import com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem;
import com.irrigation.domain.waterbalance.WaterBalanceResult;
import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * Teste de propriedade da independencia do tipo de sistema legado da area no balanco hidrico.
 */
class LegacyAreaTypeIndependencePropertyTest {

    private static final int DAYS = 7;

    // Feature: center-pivot-irrigation-timing, Property 16: Independência do tipo de sistema da área
    /**
     * Para qualquer tipo de sistema da area (todos os valores ou ausente), mesmo plano e mesmos dados diarios,
     * o balanco gravado e o mesmo obtido com a area sem tipo, e o sistema gravado e o do plano.
     *
     * <p><b>Validates: Requirements 4.9, 11.4, 11.5</b>
     */
    @Property(tries = 100)
    void balanceDoesNotDependOnAreaSystemType(
            @ForAll("planSystems") ManagementPlanIrrigationSystem planSystem,
            @ForAll("areaTypes") IrrigationSystemType areaType,
            @ForAll("weatherCents") List<Integer> etpCents,
            @ForAll("weatherCents") List<Integer> rainCents) {
        List<WaterBalanceResult> withType = run(planSystem, areaType, etpCents, rainCents);
        List<WaterBalanceResult> withoutType = run(planSystem, null, etpCents, rainCents);

        assertThat(withType).hasSize(DAYS);
        // WaterBalanceResult e um record: a igualdade compara ETc, CAD, AFDi, AFDf, DH, LA, recomendacao,
        // motivo, operatingTime, pivotTiming e irrigationSystem (BigDecimal por equals, inclusive a escala).
        assertThat(withType).isEqualTo(withoutType);

        for (WaterBalanceResult r : withType) {
            assertThat(r.irrigationSystem()).isEqualTo(planSystem);
            boolean pivotApplies = planSystem == ManagementPlanIrrigationSystem.CENTER_PIVOT && r.recommended();
            assertThat(r.pivotTiming() != null).isEqualTo(pivotApplies);
        }
    }

    private List<WaterBalanceResult> run(ManagementPlanIrrigationSystem planSystem, IrrigationSystemType areaType,
                                         List<Integer> etpCents, List<Integer> rainCents) {
        WaterBalanceServiceHarness h = WaterBalanceServiceHarness.scenarioA(DAYS, planSystem);
        Area area = h.areas.findByIdAndOwner(h.areaId, TestUsers.USER.getId()).orElseThrow();
        area.update(area.getName(), area.getAreaHectares(), area.getGeographicLocation(),
                area.getGeneralCharacteristics(), areaType, area.getSystemFlowRate(), area.getIrrigationEfficiency());
        h.areas.save(area, TestUsers.USER.getId());
        for (int d = 1; d <= DAYS; d++) {
            h.setWeather(d, cents(etpCents.get(d - 1)), cents(rainCents.get(d - 1)));
        }
        h.calculateDays(DAYS);
        List<WaterBalanceResult> results = new ArrayList<>();
        for (int d = 1; d <= DAYS; d++) {
            results.add(h.current(d).result());
        }
        return results;
    }

    private static String cents(int value) {
        return java.math.BigDecimal.valueOf(value, 2).toPlainString();
    }

    @Provide
    Arbitrary<ManagementPlanIrrigationSystem> planSystems() {
        return Arbitraries.of(ManagementPlanIrrigationSystem.values());
    }

    @Provide
    Arbitrary<IrrigationSystemType> areaTypes() {
        return Arbitraries.of(IrrigationSystemType.values()).injectNull(0.2);
    }

    @Provide
    Arbitrary<List<Integer>> weatherCents() {
        return Arbitraries.integers().between(0, 1500).list().ofSize(DAYS);
    }
}