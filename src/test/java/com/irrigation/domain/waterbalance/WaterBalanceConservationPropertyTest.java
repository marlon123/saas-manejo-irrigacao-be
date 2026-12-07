package com.irrigation.domain.waterbalance;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Arbitrary;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Propriedade 2 (metodologia 3.0): Operações e clamp do balanço.
 *
 * <p>Para qualquer entrada válida: {@code Op1 = (AFDi + P) − ETc} (IM não entra), {@code Op2 = CAD × F},
 * {@code Op3 = Op1 + LA anterior}. No {@code cycleDay = 1}, {@code AFDf = AFDi} se {@code Op1 > AFDi},
 * senão {@code Op1}; nos demais dias, {@code AFDf = Op2} se {@code Op3 > Op2}, senão {@code Op3}.
 * O DH preserva as fórmulas vigentes e nunca é negativo. {@code LA = IM + DH} quando recomendado
 * (recomendação: TR 1 exige DH ≥ 2, TR 2 exige DH ≥ 5, demais DH ≥ 3 × TR); senão 0.
 *
 * <p><b>Validates: Requirements 1 a 5 (spec afd-final-irrigation-recommendation-correction)</b>
 */
class WaterBalanceConservationPropertyTest {

    private final WaterBalanceCalculator calculator = new WaterBalanceCalculator();

    private static final BigDecimal DH_THRESHOLD_TR1 = new BigDecimal("2");
    private static final BigDecimal DH_THRESHOLD_TR2 = new BigDecimal("5");
    private static final BigDecimal THREE = new BigDecimal("3");

    @Provide
    Arbitrary<WaterBalanceInputs> anyDayInputs() {
        return Arbitraries.of(true, false).flatMap(WaterBalanceArbitraries::inputs);
    }

    // Feature: irrigation-water-balance-module, Property 2: Operações e clamp (metodologia 3.0)
    @Property(tries = 300)
    void opsAndClampHold(@ForAll("anyDayInputs") WaterBalanceInputs in) {
        WaterBalanceResult r = calculator.calculate(in);

        BigDecimal etc = in.kc().value().multiply(in.etp().value());
        BigDecimal op1 = in.precipitation().value().add(etc.negate()).add(r.afdInitial());
        BigDecimal op2 = r.cad().multiply(in.availabilityFactor().value());
        BigDecimal op3 = op1.add(in.previousDayAppliedDepth());
        boolean day1 = in.cycleContext().cycleDay().value() == 1;

        assertThat(r.etc().compareTo(etc)).isZero();

        BigDecimal expectedFinal = day1
                ? (op1.compareTo(r.afdInitial()) > 0 ? r.afdInitial() : op1)
                : (op3.compareTo(op2) > 0 ? op2 : op3);
        assertThat(r.afdFinal().compareTo(expectedFinal)).as("AFDf").isZero();

        // Clamp: AFDf nunca passa de AFDi no dia 1 nem de CAD × F nos demais
        if (day1) {
            assertThat(r.afdFinal().compareTo(r.afdInitial())).isLessThanOrEqualTo(0);
        } else {
            assertThat(r.afdFinal().compareTo(op2)).isLessThanOrEqualTo(0);
        }

        // DH preservado: AFDi − AFDf no dia 1, (CAD × F) − AFDf nos demais; nunca negativo
        BigDecimal expectedDh = day1
                ? r.afdInitial().subtract(r.afdFinal())
                : op2.subtract(r.afdFinal());
        assertThat(r.waterDeficit().compareTo(expectedDh)).as("DH").isZero();
        assertThat(r.waterDeficit().signum()).isGreaterThanOrEqualTo(0);
    }

    // Feature: irrigation-water-balance-module, Property 2: Recomendação e LA (metodologia 3.0)
    @Property(tries = 300)
    void recommendationAndAppliedDepthFollowTheRule(@ForAll("anyDayInputs") WaterBalanceInputs in) {
        WaterBalanceResult r = calculator.calculate(in);
        int tr = in.cycleContext().minIrrigationInterval().value();

        boolean expected = switch (tr) {
            case 1 -> r.waterDeficit().compareTo(DH_THRESHOLD_TR1) >= 0;
            case 2 -> r.waterDeficit().compareTo(DH_THRESHOLD_TR2) >= 0;
            default -> r.waterDeficit()
                    .compareTo(THREE.multiply(BigDecimal.valueOf(tr))) >= 0;
        };
        assertThat(r.recommended()).as("recomendado").isEqualTo(expected);
        assertThat(r.noRecommendationReason()).isNull();

        BigDecimal expectedLa = expected
                ? in.manualIrrigation().value().add(r.waterDeficit())
                : BigDecimal.ZERO;
        assertThat(r.appliedDepth().compareTo(expectedLa)).as("LA").isZero();

        if (expected) {
            assertThat(r.operatingTimeHours().compareTo(
                    r.waterDeficit().divide(in.sprinklerRate().value(), 10, java.math.RoundingMode.HALF_EVEN)))
                    .isZero();
        } else {
            assertThat(r.operatingTimeHours().compareTo(BigDecimal.ZERO)).isZero();
        }
    }
}
