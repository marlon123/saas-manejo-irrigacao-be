package com.irrigation.domain.waterbalance;

import com.irrigation.domain.model.valueobjects.ManualIrrigationDepth;
import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.BulkDensity;
import com.irrigation.domain.model.valueobjects.EtpDepth;
import com.irrigation.domain.model.valueobjects.GravimetricWaterContent;
import com.irrigation.domain.model.valueobjects.Kc;
import com.irrigation.domain.model.valueobjects.PrecipitationDepth;
import com.irrigation.domain.model.valueobjects.RootDepth;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import com.irrigation.domain.model.valueobjects.CycleDay;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.support.TestData;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Preservação da regra do intervalo mínimo de rega (TR), Fase 2 da spec
 * {@code water-balance-tr-interval-rule}. Escrito e executado sobre o código ainda NÃO corrigido.
 *
 * <p>O oráculo é um calculador de referência escrito neste teste com as fórmulas antigas de
 * ETc, CAD, AFDi, AFDf e Operating_Time. Nenhum teste depende de qual dia é a referência do
 * intervalo: só entram entradas em que {@code isBugCondition} é falsa (primeiro dia do primeiro
 * plano, {@code cycleDay = 1} de plano posterior com DH ≤ 0) e as grandezas que a correção não
 * altera (ETc, CAD, AFDi, AFDf, Operating_Time) em qualquer dia.
 *
 * <p><b>Validates: Requirements 3.1, 3.2, 3.3, 3.5</b>
 *
 * <p><b>Adaptado na tarefa 4.2 (API nova):</b> {@link #inputs}, {@link #deficitOf} e
 * {@link #imOf} concentram o acesso ao código. Na tarefa 4 o construtor de {@code WaterBalanceInputs}
 * ganha o {@code CycleContext} (TR no plano, {@code cycleDay} derivado) e {@code firstDayOfPlan}
 * vira {@code firstDayOfFirstPlan}. Os casos de "dia seguinte" passam a usar {@code cycleDay = 1}
 * (grupo {@code laterPlanFirstDayNonPositiveDeficit}) ou só as grandezas inalteradas
 * (grupos da cadeia e do Operating_Time, com qualquer contexto). Na Fase 9 mudam só os nomes:
 * {@code ManualIrrigationDepth} → {@code ManualIrrigationDepth} e {@code waterDeficit} →
 * {@code waterDeficit}.
 */
class TrIntervalPreservationPropertyTest {

    private static final BigDecimal ONE_HUNDREDTH = new BigDecimal("0.01");
    private static final int TIME_SCALE = 10;

    private final WaterBalanceCalculator calculator = new WaterBalanceCalculator();

    // ------------------------------------------------------------------ dados do teste

    /** Parâmetros fixos do plano: solo, cultura, F e taxa do aspersor. */
    record PlanParams(BigDecimal cc, BigDecimal pmp, BigDecimal density, BigDecimal rootDepth,
                      BigDecimal factor, BigDecimal rate) {
    }

    /** Entradas diárias: ETP, P, IM e KC. */
    record DayData(BigDecimal etp, BigDecimal precipitation, BigDecimal im, BigDecimal kc) {
    }

    /** Dia seguinte com a AFDf do dia anterior (cadeia ou valor arbitrário). */
    record FollowingDay(PlanParams plan, DayData day, BigDecimal previousAfdFinal) {
    }

    /** Cadeia de dias de um mesmo plano: o primeiro é o primeiro dia do primeiro plano. */
    record Chain(PlanParams plan, List<DayData> days) {
    }

    // ------------------------------------------------------------------ oráculo antigo

    /** ETc = KC × ETP. */
    private static BigDecimal oracleEtc(DayData d) {
        return d.kc().multiply(d.etp());
    }

    /** CAD = 0,01 × (CC − PMP) × D × Z. */
    private static BigDecimal oracleCad(PlanParams p) {
        return ONE_HUNDREDTH.multiply(p.cc().subtract(p.pmp())).multiply(p.density()).multiply(p.rootDepth());
    }

    /** AFDf = AFDi + (P + IM − ETc), sem arredondar nem limitar. */
    private static BigDecimal oracleAfdFinal(BigDecimal afdInitial, DayData d) {
        return afdInitial.add(d.precipitation().add(d.im()).subtract(oracleEtc(d)));
    }

    // ------------------------------------------------------------------ acesso ao código (um ponto)

    /** Contexto neutro (TR = 1): primeiro dia, ou dia seguinte com a referência no dia anterior. */
    private static WaterBalanceInputs inputs(PlanParams p, DayData d, boolean firstDayOfFirstPlan,
                                             BigDecimal previousAfdFinal) {
        return inputs(p, d, firstDayOfFirstPlan, previousAfdFinal, TestData.neutralCycleContext(firstDayOfFirstPlan));
    }

    private static WaterBalanceInputs inputs(PlanParams p, DayData d, boolean firstDayOfFirstPlan,
                                             BigDecimal previousAfdFinal, CycleContext context) {
        return new WaterBalanceInputs(
                new EtpDepth(d.etp()),
                new PrecipitationDepth(d.precipitation()),
                new ManualIrrigationDepth(d.im()),
                new GravimetricWaterContent(p.cc()),
                new GravimetricWaterContent(p.pmp()),
                new BulkDensity(p.density()),
                new RootDepth(p.rootDepth()),
                new Kc(d.kc()),
                new AvailabilityFactor(p.factor()),
                new SprinklerRate(p.rate()),
                firstDayOfFirstPlan,
                previousAfdFinal,
                context);
    }

    /** DH (déficit hídrico), resultado calculado do dia. */
    private static BigDecimal deficitOf(WaterBalanceResult r) {
        return r.waterDeficit();
    }

    /** IM (hoje chamado de Irrigação Manual), lido das entradas. */
    private static BigDecimal imOf(WaterBalanceInputs in) {
        return in.manualIrrigation().value();
    }

    // ------------------------------------------------------------------ geradores

    private static Arbitrary<BigDecimal> scaled(long min, long max, int scale) {
        return Arbitraries.longs().between(min, max).map(v -> BigDecimal.valueOf(v, scale));
    }

    /** CC ≥ PMP, D, Z, F e taxa dentro das faixas válidas. */
    @Provide
    Arbitrary<PlanParams> plans() {
        Arbitrary<BigDecimal[]> moisture = Combinators.combine(scaled(0, 10_000, 2), scaled(0, 10_000, 2))
                .as((a, b) -> a.compareTo(b) >= 0 ? new BigDecimal[] {a, b} : new BigDecimal[] {b, a});
        return Combinators.combine(
                        moisture,
                        scaled(1, 300, 2),          // D em (0, 3]
                        scaled(1, 500_000, 2),      // Z em (0, 5000]
                        scaled(1, 10_000, 4),       // F em (0, 1]
                        scaled(1, 5_000_000, 4))    // taxa em (0, 500]
                .as((m, d, z, f, rate) -> new PlanParams(m[0], m[1], d, z, f, rate));
    }

    @Provide
    Arbitrary<DayData> days() {
        return Combinators.combine(
                        WaterBalanceArbitraries.depthMm(),     // ETP
                        WaterBalanceArbitraries.depthMm(),     // P
                        WaterBalanceArbitraries.depthMm(),     // IM, 0 a 1.000, bordas frequentes
                        WaterBalanceArbitraries.kc())
                .as(DayData::new);
    }

    @Provide
    Arbitrary<Chain> chains() {
        return Combinators.combine(plans(), days().list().ofMinSize(1).ofMaxSize(10)).as(Chain::new);
    }

    @Provide
    Arbitrary<FollowingDay> followingDays() {
        Arbitrary<BigDecimal> previous = Arbitraries.bigDecimals()
                .between(new BigDecimal("-5000"), new BigDecimal("5000")).ofScale(10);
        return Combinators.combine(plans(), days(), previous).as(FollowingDay::new);
    }

    /** Dia seguinte cujo DH antigo (AFDi − AFDf) é ≤ 0: cycleDay = 1 de plano posterior com DH ≤ 0. */
    @Provide
    Arbitrary<FollowingDay> laterPlanFirstDayNonPositiveDeficit() {
        return followingDays().filter(f ->
                oracleEtc(f.day()).subtract(f.day().precipitation()).subtract(f.day().im()).signum() <= 0);
    }

    // ------------------------------------------------------------------ primeiro dia do primeiro plano

    // Preservação: primeiro dia do primeiro plano (qualquer TR, qualquer DH)
    @Property(tries = 300)
    void firstDayOfFirstPlanKeepsAfdInitialNoRecommendationReasonAndSignedDeficit(
            @ForAll("plans") PlanParams plan, @ForAll("days") DayData day) {

        WaterBalanceResult r = calculator.calculate(inputs(plan, day, true, null));

        BigDecimal cad = oracleCad(plan);
        BigDecimal afdInitial = cad.multiply(plan.factor());
        BigDecimal afdFinal = oracleAfdFinal(afdInitial, day);

        assertThat(r.cad()).isEqualByComparingTo(cad);
        assertThat(r.afdInitial()).isEqualByComparingTo(afdInitial);
        assertThat(r.afdFinal()).isEqualByComparingTo(afdFinal);
        assertThat(r.recommended()).isFalse();
        assertThat(r.noRecommendationReason()).isEqualTo(NoRecommendationReason.FIRST_DAY_OF_FIRST_CYCLE);
        assertThat(r.operatingTimeHours()).isEqualByComparingTo(BigDecimal.ZERO);
        // DH preservado, qualquer valor e qualquer sinal: AFDi − AFDf = ETc − P − IM
        assertThat(deficitOf(r)).isEqualByComparingTo(afdInitial.subtract(afdFinal));
        assertThat(deficitOf(r)).isEqualByComparingTo(
                oracleEtc(day).subtract(day.precipitation()).subtract(day.im()));
    }

    // ------------------------------------------------------------------ cycleDay = 1 com DH <= 0

    // Preservação: cycleDay = 1 de plano posterior com DH <= 0 (DH = AFDi − AFDf, sem recomendação, sem motivo)
    @Property(tries = 300)
    void laterPlanFirstDayWithNonPositiveDeficitIsNotRecommendedAndHasNoReason(
            @ForAll("laterPlanFirstDayNonPositiveDeficit") FollowingDay f) {

        // cycleDay = 1 de plano posterior: a referência é a própria data (TR = 1, daysSinceReference = 0)
        CycleContext laterPlanDayOne = new CycleContext(new CycleDay(1), new MinIrrigationInterval(1), 0);
        WaterBalanceResult r = calculator.calculate(
                inputs(f.plan(), f.day(), false, f.previousAfdFinal(), laterPlanDayOne));

        BigDecimal afdFinal = oracleAfdFinal(f.previousAfdFinal(), f.day());
        assertThat(r.afdInitial()).isEqualByComparingTo(f.previousAfdFinal());
        assertThat(r.afdFinal()).isEqualByComparingTo(afdFinal);
        assertThat(deficitOf(r)).isEqualByComparingTo(f.previousAfdFinal().subtract(afdFinal));
        assertThat(deficitOf(r).signum()).isLessThanOrEqualTo(0);
        assertThat(r.recommended()).isFalse();
        assertThat(r.noRecommendationReason()).isNull();
        assertThat(r.operatingTimeHours()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(r.operatingTimeHours().scale()).isEqualTo(TIME_SCALE);
    }

    // ------------------------------------------------------------------ grandezas inalteradas, em qualquer dia

    // Preservação: ETc, CAD, AFDi, AFDf e continuidade em cadeia, sem arredondamento
    @Property(tries = 200)
    void chainKeepsEtcCadAfdInitialAfdFinalAndContinuity(@ForAll("chains") Chain chain) {
        BigDecimal cad = oracleCad(chain.plan());
        BigDecimal expectedAfdInitial = cad.multiply(chain.plan().factor());
        BigDecimal previousActualAfdFinal = null;

        for (int i = 0; i < chain.days().size(); i++) {
            DayData day = chain.days().get(i);
            boolean first = i == 0;
            WaterBalanceResult r = calculator.calculate(inputs(chain.plan(), day, first, previousActualAfdFinal));

            assertThat(r.etc()).isEqualByComparingTo(oracleEtc(day));
            assertThat(r.cad()).isEqualByComparingTo(cad);
            assertThat(r.afdInitial()).isEqualByComparingTo(expectedAfdInitial);
            BigDecimal expectedAfdFinal = oracleAfdFinal(expectedAfdInitial, day);
            assertThat(r.afdFinal()).isEqualByComparingTo(expectedAfdFinal);

            // a AFDi do dia seguinte é a AFDf deste dia, sem arredondamento
            previousActualAfdFinal = r.afdFinal();
            expectedAfdInitial = expectedAfdFinal;
        }
    }

    // Preservação: o IM só entra em AFDf, sem limite, e não altera ETc, CAD nem AFDi
    @Property(tries = 300)
    void manualIrrigationOnlyShiftsAfdFinalWithoutAnyLimit(
            @ForAll("followingDays") FollowingDay f, @ForAll("imValues") BigDecimal otherIm) {

        DayData changed = new DayData(f.day().etp(), f.day().precipitation(), otherIm, f.day().kc());
        WaterBalanceInputs in = inputs(f.plan(), f.day(), false, f.previousAfdFinal());
        WaterBalanceInputs inChanged = inputs(f.plan(), changed, false, f.previousAfdFinal());

        WaterBalanceResult before = calculator.calculate(in);
        WaterBalanceResult after = calculator.calculate(inChanged);

        assertThat(imOf(in)).isEqualByComparingTo(f.day().im());
        assertThat(after.etc()).isEqualByComparingTo(before.etc());
        assertThat(after.cad()).isEqualByComparingTo(before.cad());
        assertThat(after.afdInitial()).isEqualByComparingTo(before.afdInitial());
        assertThat(after.afdFinal().subtract(before.afdFinal()))
                .isEqualByComparingTo(otherIm.subtract(f.day().im()));
    }

    @Provide
    Arbitrary<BigDecimal> imValues() {
        return WaterBalanceArbitraries.depthMm();
    }

    @Test
    @DisplayName("IM de 1.000 mm leva a AFDf acima da CAD, sem limite nem truncamento")
    void afdFinalMayExceedCadWithLargeManualIrrigation() {
        PlanParams plan = new PlanParams(new BigDecimal("30"), new BigDecimal("15"), new BigDecimal("1.2"),
                new BigDecimal("400"), new BigDecimal("0.5"), new BigDecimal("5"));
        DayData day = new DayData(new BigDecimal("8"), BigDecimal.ZERO, new BigDecimal("1000"), BigDecimal.ONE);

        WaterBalanceResult r = calculator.calculate(inputs(plan, day, false, new BigDecimal("20")));

        // CAD = 0,01 × 15 × 1,2 × 400 = 72; AFDf = 20 + (0 + 1000 − 8) = 1012
        assertThat(r.cad()).isEqualByComparingTo("72");
        assertThat(r.afdFinal()).isEqualByComparingTo("1012");
        assertThat(r.afdFinal()).isGreaterThan(r.cad());
    }

    // ------------------------------------------------------------------ Operating_Time

    // Preservação: Operating_Time = DH ÷ taxa (escala 10, HALF_EVEN) quando recomendado; zero caso contrário.
    // O IM não entra no Operating_Time além de seu efeito em DH. Vale para qualquer dia, qualquer referência.
    @Property(tries = 400)
    void operatingTimeIsDeficitOverRateWhenRecommendedAndZeroOtherwise(
            @ForAll("followingDays") FollowingDay f, @ForAll("anyDayKind") boolean first) {

        WaterBalanceResult r = first
                ? calculator.calculate(inputs(f.plan(), f.day(), true, null))
                : calculator.calculate(inputs(f.plan(), f.day(), false, f.previousAfdFinal()));

        assertThat(r.operatingTimeHours().scale()).isEqualTo(TIME_SCALE);
        if (r.recommended()) {
            BigDecimal expected = deficitOf(r).divide(f.plan().rate(), TIME_SCALE, RoundingMode.HALF_EVEN);
            assertThat(r.operatingTimeHours()).isEqualTo(expected);
        } else {
            assertThat(r.operatingTimeHours()).isEqualByComparingTo(BigDecimal.ZERO);
        }
    }

    @Provide
    Arbitrary<Boolean> anyDayKind() {
        return Arbitraries.of(true, false);
    }

    /** Valores do anexo: 8 mm ÷ 5 mm/h = 1,6 h exatos; taxa 3 confirma a escala 10 com arredondamento. */
    @Test
    @DisplayName("Operating_Time usa escala 10 e HALF_EVEN (valores do anexo)")
    void operatingTimeScaleAndRoundingExamples() {
        PlanParams plan = new PlanParams(new BigDecimal("30"), new BigDecimal("20"), new BigDecimal("1.00"),
                new BigDecimal("400"), new BigDecimal("0.50"), new BigDecimal("5"));
        DayData day = new DayData(new BigDecimal("8"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ONE);

        // cycleDay = 2 com AFDf anterior de 20: AFDf = 12, DH = CAD × F (20) − 12 = 8 → recomendado, 8 ÷ 5 = 1,6 h
        WaterBalanceResult r = calculator.calculate(inputs(plan, day, false, new BigDecimal("20")));
        assertThat(deficitOf(r)).isEqualByComparingTo("8");
        assertThat(r.recommended()).isTrue();
        assertThat(r.operatingTimeHours()).isEqualTo(new BigDecimal("1.6000000000"));

        // taxa 3: 8 ÷ 3 = 2,666... → 2,6666666667 na escala 10
        PlanParams rate3 = new PlanParams(plan.cc(), plan.pmp(), plan.density(), plan.rootDepth(),
                plan.factor(), new BigDecimal("3"));
        assertThat(calculator.calculate(inputs(rate3, day, false, new BigDecimal("20"))).operatingTimeHours())
                .isEqualTo(new BigDecimal("2.6666666667"));
    }

    // ------------------------------------------------------------------ cenário do anexo, só grandezas inalteradas

    @Test
    @DisplayName("Anexo 3.1 (IM = 0): ETc, AFDi e AFDf dos cinco primeiros dias, sem depender da referência")
    void annexScenarioKeepsEtcAfdInitialAndAfdFinal() {
        PlanParams plan = new PlanParams(new BigDecimal("30"), new BigDecimal("20"), new BigDecimal("1.00"),
                new BigDecimal("400"), new BigDecimal("0.50"), new BigDecimal("5"));
        DayData day = new DayData(new BigDecimal("8"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ONE);
        // AFDi: 20, 12, 4, −4, −12; AFDf: 12, 4, −4, −12, −20 (CAD = 40, CAD × F = 20, ETc = 8)
        String[] afdInitial = {"20", "12", "4", "-4", "-12"};
        String[] afdFinal = {"12", "4", "-4", "-12", "-20"};

        BigDecimal previous = null;
        for (int i = 0; i < afdInitial.length; i++) {
            WaterBalanceResult r = calculator.calculate(inputs(plan, day, i == 0, previous));
            assertThat(r.etc()).isEqualByComparingTo("8");
            assertThat(r.cad()).isEqualByComparingTo("40");
            assertThat(r.afdInitial()).isEqualByComparingTo(afdInitial[i]);
            assertThat(r.afdFinal()).isEqualByComparingTo(afdFinal[i]);
            previous = r.afdFinal();
        }
    }
}
