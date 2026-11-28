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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Cenários 3.1 e 3.2 do anexo da spec {@code water-balance-tr-interval-rule} e casos de borda do
 * calculador com a regra do intervalo mínimo de rega (TR).
 *
 * <p>Parâmetros do anexo: CC = 30 %, PMP = 20 %, D = 1,00, Z = 400 mm (CAD = 40 mm), F = 0,50
 * (CAD × F = 20 mm), KC = 1,0, ETP = 8 mm (ETc = 8 mm), P = 0, taxa de 5 mm/h, plano em 15/04/2026
 * (primeiro da área) e TR = 4.
 *
 * <p><b>Validates: Requirements 2.5, 2.6, 2.7, 2.8, 2.11, 2.13</b>
 */
class WaterBalanceTrIntervalCalculatorTest {

    private final WaterBalanceCalculator calculator = new WaterBalanceCalculator();

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    /** Dia do plano 1 (15/04 = dia 1) com o contexto informado. */
    private WaterBalanceInputs day(String im, BigDecimal previousAfdFinal, boolean firstDayOfFirstPlan,
                                   CycleContext context) {
        return new WaterBalanceInputs(
                new EtpDepth(bd("8")), new PrecipitationDepth(bd("0")), new AppliedIrrigationDepth(bd(im)),
                new GravimetricWaterContent(bd("30")), new GravimetricWaterContent(bd("20")),
                new BulkDensity(bd("1.00")), new RootDepth(bd("400")), new Kc(bd("1.0")),
                new AvailabilityFactor(bd("0.50")), new SprinklerRate(bd("5")),
                firstDayOfFirstPlan, previousAfdFinal, context);
    }

    private static CycleContext ctx(int cycleDay, int tr, int daysSinceReference) {
        return new CycleContext(new CycleDay(cycleDay), new MinIrrigationInterval(tr), daysSinceReference);
    }

    /**
     * Encadeia 15/04 em diante com TR no plano, o IM de cada dia e a referência derivada só das
     * recomendações (último dia recomendado ou o primeiro dia do plano), como o serviço faz.
     */
    private List<WaterBalanceResult> chain(int tr, String... imByDay) {
        List<WaterBalanceResult> results = new ArrayList<>();
        BigDecimal previous = null;
        int reference = 0;
        for (int i = 0; i < imByDay.length; i++) {
            CycleContext context = ctx(i + 1, tr, i - reference);
            WaterBalanceResult r = calculator.calculate(day(imByDay[i], previous, i == 0, context));
            results.add(r);
            previous = r.afdFinal();
            if (r.recommended()) {
                reference = i;
            }
        }
        return results;
    }

    private static String[] zeros(int n) {
        String[] a = new String[n];
        Arrays.fill(a, "0");
        return a;
    }

    @Test
    @DisplayName("Cenário 3.1 (IM = 0, TR = 4): DH 8 a 72, recomendações em 19/04 e 23/04, demais bloqueados")
    void scenario31() {
        List<WaterBalanceResult> r = chain(4, zeros(9));

        String[] deficit = {"8", "16", "24", "32", "40", "48", "56", "64", "72"};
        boolean[] recommended = {false, false, false, false, true, false, false, false, true};
        for (int i = 0; i < 9; i++) {
            assertThat(r.get(i).idealIrrigation()).as("DH dia %d", i + 1).isEqualByComparingTo(deficit[i]);
            assertThat(r.get(i).recommended()).as("recomendado dia %d", i + 1).isEqualTo(recommended[i]);
        }
        assertThat(r.get(0).noRecommendationReason()).isEqualTo(NoRecommendationReason.FIRST_DAY_OF_FIRST_CYCLE);
        // 16, 17 e 18/04 (dias 2 a 4): bloqueados com motivo e tempo zero, DH preservado
        for (int i = 1; i <= 3; i++) {
            assertThat(r.get(i).noRecommendationReason())
                    .isEqualTo(NoRecommendationReason.MIN_IRRIGATION_INTERVAL_NOT_REACHED);
            assertThat(r.get(i).operatingTimeHours()).isEqualByComparingTo("0");
            assertThat(r.get(i).operatingTimeHours().scale()).isEqualTo(10);
        }
        assertThat(r.get(4).noRecommendationReason()).isNull();
        assertThat(r.get(4).operatingTimeHours()).isEqualTo(bd("8.0000000000"));
        assertThat(r.get(8).operatingTimeHours()).isEqualTo(bd("14.4000000000"));
    }

    @Test
    @DisplayName("Cenário 3.2 (IM = 40 em 19/04): IM não é referência, 20/04 e 24/04 recomendam")
    void scenario32() {
        String[] im = zeros(10);
        im[4] = "40"; // 19/04
        List<WaterBalanceResult> r = chain(4, im);

        // 19/04: AFDf = −12 + 40 − 8 = 20 e DH = 20 − 20 = 0, sem recomendação
        assertThat(r.get(4).afdFinal()).isEqualByComparingTo("20");
        assertThat(r.get(4).idealIrrigation()).isEqualByComparingTo("0");
        assertThat(r.get(4).recommended()).isFalse();
        assertThat(r.get(4).noRecommendationReason()).isNull();
        // 20/04: referência 15/04 (5 dias), DH = 8, 1,6 h
        assertThat(r.get(5).idealIrrigation()).isEqualByComparingTo("8");
        assertThat(r.get(5).recommended()).isTrue();
        assertThat(r.get(5).operatingTimeHours()).isEqualTo(bd("1.6000000000"));
        // 21, 22 e 23/04 bloqueados
        for (int i = 6; i <= 8; i++) {
            assertThat(r.get(i).recommended()).isFalse();
            assertThat(r.get(i).noRecommendationReason())
                    .isEqualTo(NoRecommendationReason.MIN_IRRIGATION_INTERVAL_NOT_REACHED);
        }
        // 24/04: DH = 40, 8 h
        assertThat(r.get(9).idealIrrigation()).isEqualByComparingTo("40");
        assertThat(r.get(9).recommended()).isTrue();
        assertThat(r.get(9).operatingTimeHours()).isEqualTo(bd("8.0000000000"));
    }

    @Test
    @DisplayName("Dia limite: daysSinceReference = TR recomenda; TR − 1 bloqueia")
    void limitDay() {
        BigDecimal previous = bd("-12"); // AFDf = −20 → DH = 40
        WaterBalanceResult atLimit = calculator.calculate(day("0", previous, false, ctx(5, 4, 4)));
        WaterBalanceResult before = calculator.calculate(day("0", previous, false, ctx(5, 4, 3)));

        assertThat(atLimit.recommended()).isTrue();
        assertThat(before.recommended()).isFalse();
        assertThat(before.noRecommendationReason())
                .isEqualTo(NoRecommendationReason.MIN_IRRIGATION_INTERVAL_NOT_REACHED);
        assertThat(before.idealIrrigation()).isEqualByComparingTo("40");
    }

    @Test
    @DisplayName("DH = 0 e DH < 0 não recomendam e não têm motivo, mesmo com o intervalo cumprido")
    void zeroAndNegativeDeficit() {
        // AFDf = 28 − 8 = 20 → DH = 0
        WaterBalanceResult zero = calculator.calculate(day("0", bd("28"), false, ctx(10, 4, 9)));
        // AFDf = 40 − 8 = 32 → DH = −12
        WaterBalanceResult negative = calculator.calculate(day("0", bd("40"), false, ctx(10, 4, 9)));

        assertThat(zero.idealIrrigation()).isEqualByComparingTo("0");
        assertThat(negative.idealIrrigation()).isEqualByComparingTo("-12");
        for (WaterBalanceResult r : List.of(zero, negative)) {
            assertThat(r.recommended()).isFalse();
            assertThat(r.noRecommendationReason()).isNull();
            assertThat(r.operatingTimeHours()).isEqualByComparingTo("0");
        }
    }

    @Test
    @DisplayName("Primeiro dia do primeiro plano com TR = 10: motivo do primeiro dia, DH preservado")
    void firstDayOfFirstPlanWithHighTr() {
        WaterBalanceResult r = calculator.calculate(day("0", null, true, ctx(1, 10, 0)));

        assertThat(r.recommended()).isFalse();
        assertThat(r.noRecommendationReason()).isEqualTo(NoRecommendationReason.FIRST_DAY_OF_FIRST_CYCLE);
        assertThat(r.idealIrrigation()).isEqualByComparingTo("8");
    }

    @Test
    @DisplayName("cycleDay = 1 de plano posterior com DH > 0: bloqueado pelo intervalo (referência = o próprio dia)")
    void firstDayOfLaterPlanWithPositiveDeficitIsBlocked() {
        // AFDi = AFDf do dia anterior = 12, AFDf = 4, DH = AFDi − AFDf = 8
        WaterBalanceResult r = calculator.calculate(day("0", bd("12"), false, ctx(1, 2, 0)));

        assertThat(r.idealIrrigation()).isEqualByComparingTo("8");
        assertThat(r.recommended()).isFalse();
        assertThat(r.noRecommendationReason())
                .isEqualTo(NoRecommendationReason.MIN_IRRIGATION_INTERVAL_NOT_REACHED);
    }

    @Test
    @DisplayName("Contexto nulo (balanço legado) não é recalculado")
    void nullContextIsRejected() {
        assertThatThrownBy(() -> calculator.calculate(day("0", bd("12"), false, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Primeiro dia do primeiro plano exige cycleDay = 1")
    void firstDayRequiresCycleDayOne() {
        assertThatThrownBy(() -> day("0", null, true, ctx(2, 4, 1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("DH é calculado, nunca informado: WaterBalanceInputs não tem componente de DH")
    void inputsHaveNoDeficitComponent() {
        List<String> names = Arrays.stream(WaterBalanceInputs.class.getRecordComponents())
                .map(RecordComponent::getName).toList();

        assertThat(names).doesNotContain("idealIrrigation", "waterDeficit", "deficit");
        assertThat(names).contains("appliedIrrigation", "cycleContext", "firstDayOfFirstPlan");
        assertThat(WaterBalanceCalculator.METHODOLOGY_VERSION).isEqualTo("2.0");
    }
}
