package com.irrigation.domain.waterbalance;

import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.BulkDensity;
import com.irrigation.domain.model.valueobjects.CycleDay;
import com.irrigation.domain.model.valueobjects.EtpDepth;
import com.irrigation.domain.model.valueobjects.GravimetricWaterContent;
import com.irrigation.domain.model.valueobjects.Kc;
import com.irrigation.domain.model.valueobjects.ManualIrrigationDepth;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.domain.model.valueobjects.PrecipitationDepth;
import com.irrigation.domain.model.valueobjects.RootDepth;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regra nova de AFDf (Op1/Op2/Op3, clamp no cycleDay = 1 e nos demais dias), LA e preservação
 * de DH, conforme a spec afd-final-irrigation-recommendation-correction.
 *
 * <p>Base numérica: CC = 30, PMP = 15, D = 1,3, Z = 500 → CAD = 97,5; F = 0,5 →
 * AFDi(1º dia do 1º plano) = Op2 = 48,75. Todas as comparações com {@code compareTo}, sem
 * arredondamento.
 */
class AfdfRuleTest {

    private final WaterBalanceCalculator calculator = new WaterBalanceCalculator();

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    /** cycleDay = 1 do primeiro plano (AFDi = CAD × F = 48,75). */
    private WaterBalanceInputs firstDay(String etp, String p, String im) {
        return new WaterBalanceInputs(
                new EtpDepth(bd(etp)), new PrecipitationDepth(bd(p)), new ManualIrrigationDepth(bd(im)),
                new GravimetricWaterContent(bd("30")), new GravimetricWaterContent(bd("15")),
                new BulkDensity(bd("1.3")), new RootDepth(bd("500")), new Kc(bd("1")),
                new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("5")),
                true, null, BigDecimal.ZERO,
                new CycleContext(new CycleDay(1), new MinIrrigationInterval(1), 0));
    }

    /** Demais dias: AFDi = AFDf anterior, LA anterior informado. */
    private WaterBalanceInputs laterDay(String previousAfdFinal, String laPrevious,
                                        String etp, String p, String im, int cycleDay, int tr) {
        return new WaterBalanceInputs(
                new EtpDepth(bd(etp)), new PrecipitationDepth(bd(p)), new ManualIrrigationDepth(bd(im)),
                new GravimetricWaterContent(bd("30")), new GravimetricWaterContent(bd("15")),
                new BulkDensity(bd("1.3")), new RootDepth(bd("500")), new Kc(bd("1")),
                new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("5")),
                false, bd(previousAfdFinal), bd(laPrevious),
                new CycleContext(new CycleDay(cycleDay), new MinIrrigationInterval(tr), 1));
    }

    @Test
    @DisplayName("cycleDay = 1 seco: AFDf = Op1, DH = AFDi − AFDf, recomenda TR=1 com DH ≥ 2")
    void firstDayDryOp1BelowAfdi() {
        WaterBalanceResult r = calculator.calculate(firstDay("4", "0", "0"));
        assertThat(r.afdFinal().compareTo(bd("44.75"))).isZero();
        assertThat(r.waterDeficit().compareTo(bd("4"))).isZero();
        assertThat(r.recommended()).isTrue();
        assertThat(r.appliedDepth().compareTo(bd("4"))).isZero();
    }

    @Test
    @DisplayName("cycleDay = 1 chuvoso: Op1 > AFDi, AFDf limitada a AFDi, DH = 0, sem recomendação")
    void firstDayRainyClampsToAfdi() {
        WaterBalanceResult r = calculator.calculate(firstDay("2", "10", "0"));
        assertThat(r.afdFinal().compareTo(bd("48.75"))).isZero();
        assertThat(r.waterDeficit().compareTo(bd("0"))).isZero();
        assertThat(r.recommended()).isFalse();
        assertThat(r.appliedDepth().compareTo(bd("0"))).isZero();
        assertThat(r.operatingTimeHours().compareTo(bd("0"))).isZero();
    }

    @Test
    @DisplayName("Igualdade Op1 = AFDi no cycleDay = 1 resulta em AFDf = Op1")
    void firstDayEquality() {
        WaterBalanceResult r = calculator.calculate(firstDay("4", "4", "0"));
        assertThat(r.afdFinal().compareTo(bd("48.75"))).isZero();
        assertThat(r.waterDeficit().compareTo(bd("0"))).isZero();
    }

    @Test
    @DisplayName("IM não entra em Op1: AFDf no cycleDay = 1 independe da IM")
    void imDoesNotAffectFirstDayAfdf() {
        WaterBalanceResult semIm = calculator.calculate(firstDay("4", "0", "0"));
        WaterBalanceResult comIm = calculator.calculate(firstDay("4", "0", "3"));
        assertThat(comIm.afdFinal().compareTo(semIm.afdFinal())).isZero();
        assertThat(comIm.waterDeficit().compareTo(semIm.waterDeficit())).isZero();
        // LA, porém, soma a IM quando recomendado
        assertThat(comIm.appliedDepth().compareTo(bd("7"))).isZero();
    }

    @Test
    @DisplayName("Demais dias: AFDf = Op3 quando Op3 ≤ Op2; LA = IM + DH quando recomendado")
    void laterDayOp3BelowOp2() {
        WaterBalanceResult r = calculator.calculate(laterDay("44.75", "4", "3", "0", "0.5", 2, 1));
        assertThat(r.afdFinal().compareTo(bd("45.75"))).isZero();
        assertThat(r.waterDeficit().compareTo(bd("3"))).isZero();
        assertThat(r.recommended()).isTrue();
        assertThat(r.appliedDepth().compareTo(bd("3.5"))).isZero();
    }

    @Test
    @DisplayName("Demais dias: Op3 > Op2 limita AFDf a Op2 (CAD × F)")
    void laterDayClampsToOp2() {
        WaterBalanceResult r = calculator.calculate(laterDay("47.75", "20", "1", "0", "0", 2, 2));
        assertThat(r.afdFinal().compareTo(bd("48.75"))).isZero();
        assertThat(r.waterDeficit().compareTo(bd("0"))).isZero();
        assertThat(r.recommended()).isFalse();
        assertThat(r.appliedDepth().compareTo(bd("0"))).isZero();
    }

    @Test
    @DisplayName("Igualdade Op3 = Op2 resulta em AFDf = Op3")
    void laterDayEquality() {
        WaterBalanceResult r = calculator.calculate(laterDay("43.75", "5", "0", "0", "0", 2, 2));
        assertThat(r.afdFinal().compareTo(bd("48.75"))).isZero();
        assertThat(r.waterDeficit().compareTo(bd("0"))).isZero();
    }

    @Test
    @DisplayName("AFDi é a AFDf anterior em dia que não é o primeiro do primeiro plano")
    void afdiIsPreviousAfdf() {
        WaterBalanceResult r = calculator.calculate(laterDay("44.75", "0", "3", "0", "0", 2, 1));
        assertThat(r.afdInitial().compareTo(bd("44.75"))).isZero();
    }

    @Test
    @DisplayName("LA anterior zero com Op3 = Op1: válidos negativos/zero/decimais de DH")
    void laPreviousZero() {
        WaterBalanceResult r = calculator.calculate(laterDay("44.75", "0", "1", "0", "0", 2, 1));
        assertThat(r.afdFinal().compareTo(bd("43.75"))).isZero();
        assertThat(r.waterDeficit().compareTo(bd("5"))).isZero();
    }

    @Test
    @DisplayName("Rejeita LA anterior não zero no cycleDay = 1")
    void rejectsNonZeroLaOnFirstDay() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> calculator.calculate(laterDay("44.75", "3", "1", "0", "0", 1, 1)));
    }

    // ------------------------------------------------------------------ DH preservado

    @Test
    @DisplayName("DH preservado: AFDi − AFDf no cycleDay = 1, com decimais exatos e sem arredondamento")
    void dhFormulaFirstDayPreserved() {
        // ETc = 1 × 3,33 = 3,33; Op1 = 48,75 + 1 − 3,33 = 46,42; DH = 48,75 − 46,42 = 2,33
        WaterBalanceResult r = calculator.calculate(firstDay("3.33", "1", "0"));
        assertThat(r.waterDeficit().compareTo(bd("2.33"))).isZero();
        assertThat(r.recommended()).isTrue(); // TR = 1, DH ≥ 2
    }

    @Test
    @DisplayName("DH preservido: (CAD × F) − AFDf a partir do cycleDay = 2, escala exata")
    void dhFormulaLaterDaysPreserved() {
        // KC = 1, ETP = 2,75 → ETc = 2,75; Op1 = 44,75 − 2,75 = 42; Op3 = 42 + 4 = 46;
        // AFDf = 46; DH = 48,75 − 46 = 2,75
        WaterBalanceResult r = calculator.calculate(laterDay("44.75", "4", "2.75", "0", "0", 2, 1));
        assertThat(r.afdFinal().compareTo(bd("46"))).isZero();
        assertThat(r.waterDeficit().compareTo(bd("2.75"))).isZero();
        assertThat(r.recommended()).isTrue();
        assertThat(r.appliedDepth().compareTo(bd("2.75"))).isZero();
    }

    @Test
    @DisplayName("DH sem arredondamento: ETc com muitas casas propaga exatamente")
    void dhKeepsFullScale() {
        // KC = 0,8 × ETP = 3,33 → ETc = 2,664; Op1 = 48,75 + 0 − 2,664 = 46,086;
        // AFDf = 46,086; DH = 48,75 − 46,086 = 2,664 (exato, nenhuma casa perdida)
        WaterBalanceInputs in = new WaterBalanceInputs(
                new EtpDepth(bd("3.33")), new PrecipitationDepth(bd("0")),
                new ManualIrrigationDepth(bd("0")),
                new GravimetricWaterContent(bd("30")), new GravimetricWaterContent(bd("15")),
                new BulkDensity(bd("1.3")), new RootDepth(bd("500")), new Kc(bd("0.8")),
                new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("5")),
                true, null, BigDecimal.ZERO,
                new CycleContext(new CycleDay(1), new MinIrrigationInterval(1), 0));
        WaterBalanceResult r = calculator.calculate(in);
        assertThat(r.waterDeficit().compareTo(bd("2.664"))).isZero();
        assertThat(r.waterDeficit().scale()).isGreaterThanOrEqualTo(3);
    }

    // ------------------------------------------------------- limiares de recomendação

    private WaterBalanceResult withTr(String previousAfdFinal, String etp, int tr, int cycleDay) {
        return calculator.calculate(laterDay(previousAfdFinal, "0", etp, "0", "0", cycleDay, tr));
    }

    @Test
    @DisplayName("TR = 1: DH = 2 exato recomenda; DH = 1,99 não")
    void tr1Threshold() {
        // AFDf = 48,75 − DH: DH = 2 → previousAfd 46,75; DH = 1,99 → 46,76
        assertThat(withTr("46.75", "0", 1, 2).recommended()).isTrue();
        assertThat(withTr("46.75", "0", 1, 2).waterDeficit().compareTo(bd("2"))).isZero();
        assertThat(withTr("46.76", "0", 1, 2).recommended()).isFalse();
    }

    @Test
    @DisplayName("TR = 2: DH = 5 exato recomenda (mais brando que 3×TR = 6); DH = 4,999 não")
    void tr2Threshold() {
        assertThat(withTr("43.75", "0", 2, 2).recommended()).isTrue();
        assertThat(withTr("43.75", "0", 2, 2).waterDeficit().compareTo(bd("5"))).isZero();
        assertThat(withTr("43.751", "0", 2, 2).recommended()).isFalse();
        assertThat(withTr("43.751", "0", 2, 2).waterDeficit().compareTo(bd("4.999"))).isZero();
    }

    @Test
    @DisplayName("TR = 3: DH = 3×TR = 9 exato recomenda; DH = 8,99 não")
    void tr3Threshold() {
        assertThat(withTr("39.75", "0", 3, 2).recommended()).isTrue();
        assertThat(withTr("39.75", "0", 3, 2).waterDeficit().compareTo(bd("9"))).isZero();
        assertThat(withTr("39.76", "0", 3, 2).recommended()).isFalse();
    }

    @Test
    @DisplayName("Primeiro dia do primeiro plano pode recomendar (sem bloqueio): TR = 1, DH ≥ 2")
    void firstDayCanRecommend() {
        WaterBalanceResult r = calculator.calculate(firstDay("3", "0", "0"));
        assertThat(r.waterDeficit().compareTo(bd("3"))).isZero();
        assertThat(r.recommended()).isTrue();
        assertThat(r.appliedDepth().compareTo(bd("3"))).isZero();
        assertThat(r.noRecommendationReason()).isNull();
    }

    @Test
    @DisplayName("Sem recomendação: motivo nulo, LA = 0, tempo zero")
    void noRecommendationHasNullReasonAndZeroLa() {
        WaterBalanceResult r = calculator.calculate(firstDay("1", "0", "0"));
        assertThat(r.waterDeficit().compareTo(bd("1"))).isZero(); // DH < 2 com TR = 1
        assertThat(r.recommended()).isFalse();
        assertThat(r.noRecommendationReason()).isNull();
        assertThat(r.appliedDepth().compareTo(bd("0"))).isZero();
        assertThat(r.operatingTimeHours().compareTo(bd("0"))).isZero();
    }

    @Test
    @DisplayName("Tempo de operação = DH ÷ taxa quando recomendado")
    void operatingTimeFromDh() {
        WaterBalanceResult r = calculator.calculate(laterDay("44.75", "4", "2.75", "0", "0", 2, 1));
        assertThat(r.recommended()).isTrue();
        assertThat(r.operatingTimeHours().compareTo(new BigDecimal("0.55"))).isZero();
    }

    @Test
    @DisplayName("DH negativo nunca recomenda")
    void negativeDhNeverRecommends() {
        // P grande no cycleDay = 1: AFDf = AFDi, DH = 0; não recomendado
        WaterBalanceResult r = calculator.calculate(firstDay("2", "10", "0"));
        assertThat(r.waterDeficit().signum()).isZero();
        assertThat(r.recommended()).isFalse();
    }
}
