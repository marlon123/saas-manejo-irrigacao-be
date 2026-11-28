package com.irrigation.domain.waterbalance;

import com.irrigation.domain.model.valueobjects.AppliedIrrigationDepth;
import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.BulkDensity;
import com.irrigation.domain.model.valueobjects.CycleDay;
import com.irrigation.domain.model.valueobjects.EtpDepth;
import com.irrigation.domain.model.valueobjects.GravimetricWaterContent;
import com.irrigation.domain.model.valueobjects.Kc;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.domain.model.valueobjects.PrecipitationDepth;
import com.irrigation.domain.model.valueobjects.RootDepth;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Propriedades do calculador com a regra do intervalo mínimo de rega (TR), spec
 * {@code water-balance-tr-interval-rule}: espaçamento mínimo entre recomendações de uma cadeia,
 * monotonia em TR, preservação com TR = 1 contra um oráculo independente (cláusula 3.9) e o DH como
 * função só das entradas do dia, do contexto e de AFDf.
 *
 * <p><b>Validates: Requirements 2.5, 2.6, 2.7, 2.8, 2.11, 3.1, 3.2, 3.3, 3.9</b>
 */
class WaterBalanceTrIntervalCalculatorPropertyTest {

    private static final BigDecimal ONE_HUNDREDTH = new BigDecimal("0.01");

    private final WaterBalanceCalculator calculator = new WaterBalanceCalculator();

    /** Entradas diárias da cadeia: ETP, P e IM. */
    record DayData(BigDecimal etp, BigDecimal precipitation, BigDecimal im) {
    }

    /** Cadeia de um único plano, com TR e o fator F. */
    record Chain(int tr, BigDecimal factor, List<DayData> days) {
    }

    @Provide
    Arbitrary<Chain> chains() {
        Arbitrary<DayData> day = Combinators.combine(
                        WaterBalanceArbitraries.depthMm(), WaterBalanceArbitraries.depthMm(),
                        WaterBalanceArbitraries.depthMm())
                .as(DayData::new);
        // F de 0,01 a 1,00; 1 a 40 dias
        return Combinators.combine(
                        WaterBalanceArbitraries.tr(), WaterBalanceArbitraries.availabilityFactor(),
                        day.list().ofMinSize(1).ofMaxSize(40))
                .as(Chain::new);
    }

    private WaterBalanceInputs inputs(Chain chain, DayData d, BigDecimal previousAfdFinal, CycleContext context) {
        return new WaterBalanceInputs(
                new EtpDepth(d.etp()), new PrecipitationDepth(d.precipitation()), new AppliedIrrigationDepth(d.im()),
                new GravimetricWaterContent(new BigDecimal("30")), new GravimetricWaterContent(new BigDecimal("20")),
                new BulkDensity(new BigDecimal("1.00")), new RootDepth(new BigDecimal("400")),
                new Kc(BigDecimal.ONE), new AvailabilityFactor(chain.factor()),
                new SprinklerRate(new BigDecimal("5")), previousAfdFinal == null, previousAfdFinal, context);
    }

    /** Resultado de cada dia da cadeia; a referência vem só das recomendações (o IM não conta). */
    private List<WaterBalanceResult> run(Chain chain, int tr) {
        List<WaterBalanceResult> results = new ArrayList<>();
        BigDecimal previous = null;
        int reference = 0;
        for (int i = 0; i < chain.days().size(); i++) {
            CycleContext context = new CycleContext(new CycleDay(i + 1), new MinIrrigationInterval(tr), i - reference);
            WaterBalanceResult r = calculator.calculate(inputs(chain, chain.days().get(i), previous, context));
            results.add(r);
            previous = r.afdFinal();
            if (r.recommended()) {
                reference = i;
            }
        }
        return results;
    }

    // Feature: water-balance-tr-interval-rule, Property 1: depois de uma recomendação em D, a próxima só em D + TR
    @Property(tries = 200)
    void recommendationsAreAtLeastTrDaysApartAndEveryBlockedDayIsInsideTheInterval(@ForAll("chains") Chain chain) {
        List<WaterBalanceResult> results = run(chain, chain.tr());

        int reference = 0;
        for (int i = 0; i < results.size(); i++) {
            WaterBalanceResult r = results.get(i);
            if (r.recommended()) {
                assertThat(r.idealIrrigation().signum()).isPositive();
                // a primeira recomendação só pode ocorrer a TR dias do primeiro dia, as seguintes a TR da anterior
                assertThat(i - reference).as("dia %d", i + 1).isGreaterThanOrEqualTo(chain.tr());
                reference = i;
            } else if (r.noRecommendationReason() == NoRecommendationReason.MIN_IRRIGATION_INTERVAL_NOT_REACHED) {
                assertThat(r.idealIrrigation().signum()).isPositive();
                assertThat(i - reference).isLessThan(chain.tr());
                assertThat(r.operatingTimeHours()).isEqualByComparingTo(BigDecimal.ZERO);
            }
        }
    }

    // Feature: water-balance-tr-interval-rule, Property 1: monotonia em TR para o mesmo dia
    @Property(tries = 300)
    void aLargerTrNeverRecommendsWhereASmallerOneDoesNot(
            @ForAll("followingDayInputs") WaterBalanceInputs in, @ForAll("trPair") int[] pair) {
        CycleContext base = in.cycleContext();
        WaterBalanceResult small = calculator.calculate(withTr(in, base, pair[0]));
        WaterBalanceResult large = calculator.calculate(withTr(in, base, pair[1]));

        // pair[0] <= pair[1]: recomendado com o TR maior implica recomendado com o menor
        if (large.recommended()) {
            assertThat(small.recommended()).isTrue();
        }
        // o TR só decide a recomendação: DH e AFD não mudam
        assertThat(large.idealIrrigation().compareTo(small.idealIrrigation())).isZero();
        assertThat(large.afdFinal().compareTo(small.afdFinal())).isZero();
    }

    @Provide
    Arbitrary<WaterBalanceInputs> followingDayInputs() {
        return WaterBalanceArbitraries.inputs(false);
    }

    @Provide
    Arbitrary<int[]> trPair() {
        return Combinators.combine(WaterBalanceArbitraries.tr(), WaterBalanceArbitraries.tr())
                .as((a, b) -> new int[] {Math.min(a, b), Math.max(a, b)});
    }

    private WaterBalanceInputs withTr(WaterBalanceInputs in, CycleContext base, int tr) {
        return new WaterBalanceInputs(in.etp(), in.precipitation(), in.appliedIrrigation(), in.fieldCapacity(),
                in.permanentWiltingPoint(), in.bulkDensity(), in.rootDepth(), in.kc(), in.availabilityFactor(),
                in.sprinklerRate(), in.firstDayOfFirstPlan(), in.previousAfdFinal(),
                new CycleContext(base.cycleDay(), new MinIrrigationInterval(tr), base.daysSinceReference()));
    }

    // Feature: water-balance-tr-interval-rule, Property 5: preservação com TR = 1 (cláusula 3.9)
    @Property(tries = 200)
    void withTrOneEveryPositiveDeficitFromCycleDayTwoIsRecommended(@ForAll("chains") Chain chain) {
        List<WaterBalanceResult> results = run(chain, 1);

        // oráculo independente: fórmulas de ETc, CAD e AFD escritas aqui, sem usar o calculador
        BigDecimal cad = ONE_HUNDREDTH.multiply(new BigDecimal("10")).multiply(BigDecimal.ONE)
                .multiply(new BigDecimal("400"));
        BigDecimal cadTimesF = cad.multiply(chain.factor());
        BigDecimal afdInitial = cadTimesF;
        for (int i = 0; i < results.size(); i++) {
            DayData d = chain.days().get(i);
            BigDecimal afdFinal = afdInitial.add(d.precipitation().add(d.im()).subtract(d.etp()));
            WaterBalanceResult r = results.get(i);
            assertThat(r.afdInitial().compareTo(afdInitial)).isZero();
            assertThat(r.afdFinal().compareTo(afdFinal)).isZero();
            if (i == 0) {
                assertThat(r.recommended()).isFalse();
                assertThat(r.noRecommendationReason()).isEqualTo(NoRecommendationReason.FIRST_DAY_OF_FIRST_CYCLE);
                assertThat(r.idealIrrigation().compareTo(afdInitial.subtract(afdFinal))).isZero();
            } else {
                BigDecimal deficit = cadTimesF.subtract(afdFinal);
                assertThat(r.idealIrrigation().compareTo(deficit)).isZero();
                // com TR = 1 a recomendação é exatamente DH > 0 (a referência é no máximo o dia anterior)
                assertThat(r.recommended()).as("dia %d", i + 1).isEqualTo(deficit.signum() > 0);
                assertThat(r.noRecommendationReason()).isNull();
                BigDecimal expectedTime = r.recommended()
                        ? deficit.divide(new BigDecimal("5"), 10, RoundingMode.HALF_EVEN)
                        : BigDecimal.ZERO.setScale(10);
                assertThat(r.operatingTimeHours()).isEqualTo(expectedTime);
            }
            afdInitial = afdFinal;
        }
    }

    // Feature: water-balance-tr-interval-rule, Property 1: DH é função só das entradas do dia, do contexto e de AFDf
    @Property(tries = 200)
    void deficitDependsOnlyOnTheDayInputsTheContextAndAfdFinal(@ForAll("followingDayInputs") WaterBalanceInputs in) {
        WaterBalanceResult r = calculator.calculate(in);

        BigDecimal cadTimesF = r.cad().multiply(in.availabilityFactor().value());
        BigDecimal reference = in.cycleContext().cycleDay().value() == 1 ? in.previousAfdFinal() : cadTimesF;
        assertThat(r.idealIrrigation().compareTo(reference.subtract(r.afdFinal()))).isZero();
        // o mesmo conjunto de entradas dá o mesmo DH
        assertThat(calculator.calculate(in).idealIrrigation().compareTo(r.idealIrrigation())).isZero();
    }
}
