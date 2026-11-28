package com.irrigation.application.service;

import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.domain.waterbalance.NoRecommendationReason;
import com.irrigation.domain.waterbalance.WaterBalanceResult;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;
import net.jqwik.api.constraints.IntRange;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static com.irrigation.application.service.TrIntervalScenario.date;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Propriedades do serviço para a regra do intervalo mínimo de rega (TR), sobre o cenário do anexo
 * (CAD = 40 mm, CAD × F = 20 mm, taxa de 5 mm/h, plano em 15/04/2026) com meteorologia e IM arbitrários:
 *
 * <ul>
 *   <li>referência e recomendação contra um oráculo simples sobre a lista de dias recomendados;</li>
 *   <li>o IM não é irrigação nem referência (PA-19);</li>
 *   <li>reprocessar equivale a recalcular a cadeia do zero com os dados novos.</li>
 * </ul>
 *
 * <p><b>Validates: Requirements 2.3, 2.4, 2.5, 2.6, 2.7, 2.8, 2.10, 2.11</b>
 */
class WaterBalanceTrIntervalServicePropertyTest {

    /** CAD × F do cenário do anexo (mm). */
    private static final BigDecimal CAD_TIMES_F = new BigDecimal("20");
    private static final BigDecimal RATE = new BigDecimal("5");
    private static final int FIXED_DAYS = 10;

    private record Day(int etpHundredths, int precipitationHundredths, int imHundredths) {
        String etp() {
            return mm(etpHundredths);
        }

        String precipitation() {
            return mm(precipitationHundredths);
        }

        String im() {
            return mm(imHundredths);
        }
    }

    private static String mm(int hundredths) {
        return BigDecimal.valueOf(hundredths, 2).toPlainString();
    }

    private static Arbitrary<Day> dayArbitrary(int imWeightZero, int imWeightPositive) {
        Arbitrary<Integer> zero = Arbitraries.just(0);
        Arbitrary<Integer> positive = Arbitraries.integers().between(1, 4000);
        Arbitrary<Integer> im = Arbitraries.frequencyOf(
                Tuple.of(imWeightZero, zero),
                Tuple.of(imWeightPositive, positive));
        return net.jqwik.api.Combinators.combine(
                Arbitraries.integers().between(100, 2000), Arbitraries.integers().between(0, 1500), im)
                .as(Day::new);
    }

    @Provide
    Arbitrary<List<Day>> days() {
        return dayArbitrary(6, 4).list().ofMinSize(2).ofMaxSize(16);
    }

    @Provide
    Arbitrary<List<Day>> daysWithManualIrrigation() {
        return dayArbitrary(1, 4).list().ofMinSize(2).ofMaxSize(16);
    }

    @Provide
    Arbitrary<List<Day>> fixedDays() {
        return dayArbitrary(6, 4).list().ofSize(FIXED_DAYS);
    }

    private static TrIntervalScenario calculated(int tr, List<Day> days) {
        TrIntervalScenario s = TrIntervalScenario.create(tr, 0);
        for (int i = 0; i < days.size(); i++) {
            Day d = days.get(i);
            s.setDay(date(i), d.etp(), d.precipitation(), d.im());
        }
        s.calculateRange(date(0), date(days.size() - 1));
        return s;
    }

    private static List<Boolean> recommendations(TrIntervalScenario s, int n) {
        List<Boolean> list = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            list.add(s.recommended(date(i)));
        }
        return list;
    }

    // Feature: water-balance-tr-interval-rule, Property 1: referência e recomendação contra o oráculo
    @Property(tries = 100)
    void referenceAndRecommendationMatchTheOracle(@ForAll @IntRange(min = 1, max = 10) int tr,
                                                  @ForAll("days") List<Day> days) {
        TrIntervalScenario s = calculated(tr, days);
        int n = days.size();
        int lastRecommended = -1; // índice do último dia recomendado (oráculo: só a lista de recomendações)
        BigDecimal previousAfdFinal = null;

        for (int i = 0; i < n; i++) {
            LocalDate date = date(i);
            DailyWaterBalance b = s.stored(date);
            WaterBalanceResult r = b.result();
            int reference = lastRecommended >= 0 ? lastRecommended : 0;
            int expectedDaysSince = i - reference;

            assertThat(b.inputs().cycleContext().cycleDay().value()).as("cycleDay do dia %d", i).isEqualTo(i + 1);
            assertThat(b.inputs().cycleContext().minIrrigationInterval().value()).isEqualTo(tr);
            assertThat(b.inputs().cycleContext().daysSinceReference()).as("daysSinceReference do dia %d", i)
                    .isEqualTo(expectedDaysSince);
            // continuidade da AFD (a recomendação não altera a AFDf: o IM é o único acréscimo)
            if (i > 0) {
                assertThat(r.afdInitial()).isEqualByComparingTo(previousAfdFinal);
            }
            previousAfdFinal = r.afdFinal();

            // DH: AFDi − AFDf no cycleDay = 1; CAD × F − AFDf a partir do cycleDay = 2
            BigDecimal expectedDeficit = i == 0 ? r.afdInitial().subtract(r.afdFinal())
                    : CAD_TIMES_F.subtract(r.afdFinal());
            assertThat(r.idealIrrigation()).as("DH do dia %d", i).isEqualByComparingTo(expectedDeficit);

            boolean expectedRecommended = i > 0 && expectedDeficit.signum() > 0 && expectedDaysSince >= tr;
            assertThat(r.recommended()).as("recomendado no dia %d", i).isEqualTo(expectedRecommended);
            NoRecommendationReason expectedReason = i == 0 ? NoRecommendationReason.FIRST_DAY_OF_FIRST_CYCLE
                    : expectedRecommended || expectedDeficit.signum() <= 0 ? null
                    : NoRecommendationReason.MIN_IRRIGATION_INTERVAL_NOT_REACHED;
            assertThat(r.noRecommendationReason()).as("motivo no dia %d", i).isEqualTo(expectedReason);
            BigDecimal expectedHours = expectedRecommended
                    ? expectedDeficit.divide(RATE, 10, RoundingMode.HALF_EVEN)
                    : BigDecimal.ZERO;
            assertThat(r.operatingTimeHours()).as("Operating_Time no dia %d", i).isEqualByComparingTo(expectedHours);

            if (expectedRecommended) {
                // depois de uma recomendação em D, nenhuma outra antes de D + TR
                if (lastRecommended >= 0) {
                    assertThat(i - lastRecommended).isGreaterThanOrEqualTo(tr);
                }
                lastRecommended = i;
            }
        }
    }

    // Feature: water-balance-tr-interval-rule, Property 1: o IM não é irrigação nem referência (PA-19)
    @Property(tries = 100)
    void manualIrrigationIsNeitherIrrigationNorReference(@ForAll @IntRange(min = 1, max = 10) int tr,
                                                         @ForAll("daysWithManualIrrigation") List<Day> days) {
        TrIntervalScenario withIm = calculated(tr, days);
        List<Day> withoutIm = days.stream().map(d -> new Day(d.etpHundredths(), d.precipitationHundredths(), 0))
                .toList();
        TrIntervalScenario noIm = calculated(tr, withoutIm);
        int n = days.size();
        List<Boolean> recWith = recommendations(withIm, n);
        List<Boolean> recWithout = recommendations(noIm, n);

        for (int i = 0; i < n; i++) {
            // O IM só chega à referência pelas recomendações que provoca: com as mesmas recomendações
            // anteriores ao dia, a distância até a referência é a mesma, com ou sem IM.
            if (recWith.subList(0, i).equals(recWithout.subList(0, i))) {
                assertThat(withIm.daysSinceReference(date(i))).as("dia %d", i)
                        .isEqualTo(noIm.daysSinceReference(date(i)));
            }
            // Dia sem recomendação (mesmo com IM > 0) nunca zera a distância: o seguinte soma 1.
            if (i + 1 < n) {
                int expectedNext = recWith.get(i) ? 1 : withIm.daysSinceReference(date(i)) + 1;
                assertThat(withIm.daysSinceReference(date(i + 1))).as("dia %d", i + 1).isEqualTo(expectedNext);
            }
        }
    }

    // Feature: water-balance-tr-interval-rule, Property 3: reprocessar equivale a recalcular
    @Property(tries = 100)
    void reprocessEqualsRecalculatingTheChain(@ForAll @IntRange(min = 1, max = 10) int tr,
                                              @ForAll("fixedDays") List<Day> original,
                                              @ForAll("fixedDays") List<Day> changed,
                                              @ForAll @IntRange(min = 0, max = FIXED_DAYS - 1) int start,
                                              @ForAll boolean applyChanges) {
        // dias anteriores ao início do reprocessamento não mudam; a partir dele os dados podem mudar
        List<Day> updated = new ArrayList<>(original);
        if (applyChanges) {
            for (int i = start; i < FIXED_DAYS; i++) {
                updated.set(i, changed.get(i));
            }
        }
        TrIntervalScenario reprocessed = calculated(tr, original);
        for (int i = start; i < FIXED_DAYS; i++) {
            Day d = updated.get(i);
            reprocessed.setDay(date(i), d.etp(), d.precipitation(), d.im());
        }
        TrIntervalScenario recalculated = calculated(tr, updated);

        reprocessed.reprocess(date(start));

        for (int i = 0; i < FIXED_DAYS; i++) {
            DailyWaterBalance a = reprocessed.stored(date(i));
            DailyWaterBalance b = recalculated.stored(date(i));
            assertThat(a.revision()).as("revisão do dia %d", i).isEqualTo(i >= start ? 2 : 1);
            assertThat(a.inputs().cycleContext()).as("contexto do dia %d", i).isEqualTo(b.inputs().cycleContext());
            assertSameResult(a.result(), b.result(), i);
        }
    }

    private static void assertSameResult(WaterBalanceResult a, WaterBalanceResult b, int day) {
        assertThat(a.etc()).as("ETc %d", day).isEqualByComparingTo(b.etc());
        assertThat(a.cad()).as("CAD %d", day).isEqualByComparingTo(b.cad());
        assertThat(a.afdInitial()).as("AFDi %d", day).isEqualByComparingTo(b.afdInitial());
        assertThat(a.afdFinal()).as("AFDf %d", day).isEqualByComparingTo(b.afdFinal());
        assertThat(a.idealIrrigation()).as("DH %d", day).isEqualByComparingTo(b.idealIrrigation());
        assertThat(a.recommended()).as("recomendado %d", day).isEqualTo(b.recommended());
        assertThat(a.noRecommendationReason()).as("motivo %d", day).isEqualTo(b.noRecommendationReason());
        assertThat(a.operatingTimeHours()).as("Operating_Time %d", day).isEqualByComparingTo(b.operatingTimeHours());
    }
}
