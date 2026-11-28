package com.irrigation.domain.waterbalance;

import com.irrigation.domain.model.valueobjects.AppliedIrrigationDepth;
import com.irrigation.domain.model.valueobjects.EtpDepth;
import com.irrigation.domain.model.valueobjects.Kc;
import com.irrigation.domain.model.valueobjects.PrecipitationDepth;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Propriedade 5: Regra de recomendação (revista pela regra do intervalo mínimo de rega, TR).
 *
 * <p>Para qualquer entrada válida, o dia é recomendado se e somente se {@code DH > 0}, o dia não é o
 * primeiro do primeiro plano e {@code daysSinceReference >= TR}. O motivo
 * {@code FIRST_DAY_OF_FIRST_CYCLE} existe se e somente se o dia é o primeiro do primeiro plano, e
 * {@code MIN_IRRIGATION_INTERVAL_NOT_REACHED} se e somente se DH &gt; 0 fora do primeiro dia e antes do
 * intervalo. Dia não recomendado tem tempo de funcionamento zero. DH é preservado com seu sinal, e IM
 * (campo da entrada) nunca é alterado nem substituído por DH.
 *
 * <p><b>Validates: Requirements 9.2, 9.3, 9.4, 9.5, 9.6, 10.2, 6.8, 2.5, 2.6, 2.7, 2.8</b>
 */
class RecommendationRulePropertyTest {

    private final WaterBalanceCalculator calculator = new WaterBalanceCalculator();

    @Provide
    Arbitrary<WaterBalanceInputs> anyDay() {
        return Arbitraries.of(true, false).flatMap(WaterBalanceArbitraries::inputs);
    }

    @Provide
    Arbitrary<WaterBalanceInputs> firstDay() {
        return WaterBalanceArbitraries.inputs(true);
    }

    @Provide
    Arbitrary<WaterBalanceInputs> followingDay() {
        return WaterBalanceArbitraries.inputs(false);
    }

    /**
     * Dia seguinte com KC = 1, P = 0 e IM = ETP (ETc = IM) e AFDf anterior = CAD × F. Então
     * AFDf = CAD × F e DH = 0 exatamente, tanto no {@code cycleDay = 1} quanto a partir do 2.
     */
    @Provide
    Arbitrary<WaterBalanceInputs> followingDayWithZeroDeficit() {
        return Arbitraries.integers().between(0, 100_000).flatMap(cents ->
                WaterBalanceArbitraries.inputs(false).map(in -> {
                    BigDecimal cad = new BigDecimal("0.01")
                            .multiply(in.fieldCapacity().value().subtract(in.permanentWiltingPoint().value()))
                            .multiply(in.bulkDensity().value())
                            .multiply(in.rootDepth().value());
                    return new WaterBalanceInputs(
                            new EtpDepth(BigDecimal.valueOf(cents, 2)),
                            new PrecipitationDepth(BigDecimal.ZERO),
                            new AppliedIrrigationDepth(BigDecimal.valueOf(cents, 2)),
                            in.fieldCapacity(), in.permanentWiltingPoint(), in.bulkDensity(), in.rootDepth(),
                            new Kc(BigDecimal.ONE),
                            in.availabilityFactor(), in.sprinklerRate(), false,
                            cad.multiply(in.availabilityFactor().value()), in.cycleContext());
                }));
    }

    // Feature: water-balance-tr-interval-rule, Property 1: regra de recomendação com intervalo mínimo
    @Property(tries = 300)
    void recommendedIffPositiveDeficitNotFirstDayAndIntervalReached(@ForAll("anyDay") WaterBalanceInputs in) {
        WaterBalanceResult r = calculator.calculate(in);
        CycleContext ctx = in.cycleContext();
        boolean positive = r.idealIrrigation().signum() > 0;
        boolean intervalReached = ctx.daysSinceReference() >= ctx.minIrrigationInterval().value();

        assertThat(r.recommended()).isEqualTo(positive && !in.firstDayOfFirstPlan() && intervalReached);

        assertThat(r.noRecommendationReason() == NoRecommendationReason.FIRST_DAY_OF_FIRST_CYCLE)
                .isEqualTo(in.firstDayOfFirstPlan());
        assertThat(r.noRecommendationReason() == NoRecommendationReason.MIN_IRRIGATION_INTERVAL_NOT_REACHED)
                .isEqualTo(positive && !in.firstDayOfFirstPlan() && !intervalReached);

        // motivo de intervalo implica não recomendado
        if (r.noRecommendationReason() != null) {
            assertThat(r.recommended()).isFalse();
        }
        if (!r.recommended()) {
            assertThat(r.operatingTimeHours().compareTo(BigDecimal.ZERO)).isZero();
        }
    }

    // Feature: water-balance-tr-interval-rule, Property 1: fórmula de DH por cycleDay
    @Property(tries = 300)
    void deficitFollowsTheFormulaOfTheCycleDay(@ForAll("anyDay") WaterBalanceInputs in) {
        WaterBalanceResult r = calculator.calculate(in);
        BigDecimal reference = in.cycleContext().cycleDay().value() == 1
                ? r.afdInitial()
                : r.cad().multiply(in.availabilityFactor().value());

        assertThat(r.idealIrrigation().compareTo(reference.subtract(r.afdFinal()))).isZero();
    }

    // Feature: water-balance-tr-interval-rule, Property 1: primeiro dia do primeiro plano
    @Property(tries = 300)
    void firstDayIsNeverRecommendedAndKeepsSignedDeficit(@ForAll("firstDay") WaterBalanceInputs in) {
        WaterBalanceResult r = calculator.calculate(in);

        assertThat(r.recommended()).isFalse();
        assertThat(r.operatingTimeHours().compareTo(BigDecimal.ZERO)).isZero();
        // a restrição do primeiro dia tem precedência sobre a do intervalo, qualquer que seja o TR
        assertThat(r.noRecommendationReason()).isEqualTo(NoRecommendationReason.FIRST_DAY_OF_FIRST_CYCLE);
        // DH é preservado com o sinal, seja positivo, zero ou negativo
        assertThat(r.idealIrrigation().compareTo(r.afdInitial().subtract(r.afdFinal()))).isZero();
        BigDecimal etc = in.kc().value().multiply(in.etp().value());
        BigDecimal expected = etc.subtract(in.precipitation().value()).subtract(in.appliedIrrigation().value());
        assertThat(r.idealIrrigation().compareTo(expected)).isZero();
    }

    // Feature: water-balance-tr-interval-rule, Property 1: DH não positivo nunca tem motivo nem tempo
    @Property(tries = 300)
    void followingDayWithNonPositiveDeficitHasNoReasonAndZeroTime(
            @ForAll("followingDay") WaterBalanceInputs in) {
        WaterBalanceResult r = calculator.calculate(in);

        if (r.idealIrrigation().signum() <= 0) {
            assertThat(r.recommended()).isFalse();
            assertThat(r.noRecommendationReason()).isNull();
            assertThat(r.operatingTimeHours().compareTo(BigDecimal.ZERO)).isZero();
        } else if (r.recommended()) {
            assertThat(r.noRecommendationReason()).isNull();
            assertThat(r.operatingTimeHours().signum()).isPositive();
        } else {
            assertThat(r.noRecommendationReason())
                    .isEqualTo(NoRecommendationReason.MIN_IRRIGATION_INTERVAL_NOT_REACHED);
            // DH preservado com sinal mesmo bloqueado
            assertThat(r.idealIrrigation().signum()).isPositive();
        }
    }

    // Feature: water-balance-tr-interval-rule, Property 1: DH zero não recomenda
    @Property(tries = 100)
    void zeroDeficitIsNotRecommended(@ForAll("followingDayWithZeroDeficit") WaterBalanceInputs in) {
        WaterBalanceResult r = calculator.calculate(in);

        assertThat(r.idealIrrigation().signum()).isZero();
        assertThat(r.recommended()).isFalse();
        assertThat(r.noRecommendationReason()).isNull();
        assertThat(r.operatingTimeHours().compareTo(BigDecimal.ZERO)).isZero();
    }

    // Feature: water-balance-tr-interval-rule, Property 1: DH é calculado, nunca informado
    @Property(tries = 200)
    void imAndDeficitAreDistinctQuantities(
            @ForAll("anyDay") WaterBalanceInputs in,
            @ForAll("imValues") BigDecimal otherIm) {

        BigDecimal originalIm = in.appliedIrrigation().value();
        WaterBalanceInputs changed = new WaterBalanceInputs(
                in.etp(), in.precipitation(), new AppliedIrrigationDepth(otherIm),
                in.fieldCapacity(), in.permanentWiltingPoint(), in.bulkDensity(), in.rootDepth(),
                in.kc(), in.availabilityFactor(), in.sprinklerRate(),
                in.firstDayOfFirstPlan(), in.previousAfdFinal(), in.cycleContext());

        WaterBalanceResult before = calculator.calculate(in);
        WaterBalanceResult after = calculator.calculate(changed);

        // o cálculo não sobrescreve o IM nas entradas
        assertThat(in.appliedIrrigation().value()).isEqualByComparingTo(originalIm);
        assertThat(changed.appliedIrrigation().value()).isEqualByComparingTo(otherIm);

        // alterar o IM muda o DH exatamente em −ΔIM, nas duas fórmulas
        BigDecimal delta = otherIm.subtract(originalIm);
        assertThat(after.idealIrrigation().compareTo(before.idealIrrigation().subtract(delta))).isZero();
    }

    @Provide
    Arbitrary<BigDecimal> imValues() {
        return WaterBalanceArbitraries.depthMm();
    }
}
