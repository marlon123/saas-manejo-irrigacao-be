package com.irrigation.domain.waterbalance;

import com.irrigation.application.waterbalance.PresentationRounding;
import com.irrigation.application.waterbalance.PresentationRounding.OperatingTimeView;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cenários A, B, C e E recalculados para a metodologia 3.0 (Op1/Op2/Op3, clamp, LA e recomendação
 * por TR e DH), linha a linha. Todos os valores são comparados com {@code compareTo}, sem
 * arredondamento intermediário.
 *
 * <p>Base: CC = 30, PMP = 15, D = 1,2, Z = 400 → CAD = 72; KC = 0,8; TR = 1.
 */
class WaterBalanceScenariosTest {

    private final WaterBalanceCalculator calculator = new WaterBalanceCalculator();

    /** Entradas diárias: ETP, P e IM. */
    private record Day(String etp, String p, String im) {
    }

    /** Linha esperada da tabela: ETc, AFDi, AFDf, DH, recomendado, horas, LA. */
    private record Expected(String etc, String afdi, String afdf, String deficit, String la,
                            boolean recommended, String hours) {
    }

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    /** Dia isolado: cycleDay 1 (primeiro dia do primeiro plano) ou 2, LA anterior zero. */
    private WaterBalanceInputs inputs(Day d, String f, String rate, BigDecimal previousAfdFinal) {
        boolean first = previousAfdFinal == null;
        return inputs(d, f, rate, previousAfdFinal, BigDecimal.ZERO,
                TestData.neutralCycleContext(first));
    }

    private WaterBalanceInputs inputs(Day d, String f, String rate, BigDecimal previousAfdFinal,
                                      BigDecimal laPrevious, CycleContext context) {
        boolean first = previousAfdFinal == null;
        return new WaterBalanceInputs(
                new EtpDepth(bd(d.etp())),
                new PrecipitationDepth(bd(d.p())),
                new ManualIrrigationDepth(bd(d.im())),
                new GravimetricWaterContent(bd("30")),
                new GravimetricWaterContent(bd("15")),
                new BulkDensity(bd("1.2")),
                new RootDepth(bd("400")),
                new Kc(bd("0.8")),
                new AvailabilityFactor(bd(f)),
                new SprinklerRate(bd(rate)),
                first,
                previousAfdFinal,
                laPrevious,
                context);
    }

    /**
     * Encadeia os dias de um único plano com TR = 1 (cycleDay = i + 1) e confere cada linha.
     * O LA do dia anterior alimenta o Op3 do dia corrente.
     */
    private void runChain(List<Day> days, List<Expected> rows, String f, String cad) {
        assertThat(days).hasSameSizeAs(rows);
        BigDecimal previous = null;
        BigDecimal laPrevious = BigDecimal.ZERO;
        for (int i = 0; i < days.size(); i++) {
            String label = "dia " + (i + 1);
            CycleContext context = new CycleContext(new CycleDay(i + 1), new MinIrrigationInterval(1));
            WaterBalanceInputs in = inputs(days.get(i), f, "6", previous, laPrevious, context);
            WaterBalanceResult r = calculator.calculate(in);
            Expected e = rows.get(i);

            assertThat(r.cad()).as(label + " CAD").isEqualByComparingTo(cad);
            assertThat(r.etc()).as(label + " ETc").isEqualByComparingTo(e.etc());
            assertThat(r.afdInitial()).as(label + " AFDi").isEqualByComparingTo(e.afdi());
            assertThat(r.afdFinal()).as(label + " AFDf").isEqualByComparingTo(e.afdf());
            assertThat(r.waterDeficit()).as(label + " DH").isEqualByComparingTo(e.deficit());
            assertThat(r.appliedDepth()).as(label + " LA").isEqualByComparingTo(e.la());
            assertThat(r.recommended()).as(label + " recomendado").isEqualTo(e.recommended());
            assertThat(r.operatingTimeHours()).as(label + " horas").isEqualByComparingTo(e.hours());
            assertThat(r.noRecommendationReason()).as(label + " motivo").isNull();

            previous = r.afdFinal();
            laPrevious = r.appliedDepth();
        }
    }

    private static final List<Day> SCENARIO_A_DAYS = List.of(
            new Day("5.00", "0", "0"),
            new Day("6.25", "0", "0"),
            new Day("7.50", "2", "5"),
            new Day("6.25", "0", "0"),
            new Day("10.00", "0", "12"),
            new Day("5.00", "0", "0"),
            new Day("15.00", "0", "0"));

    @Test
    @DisplayName("Cenário A: 7 dias, CAD 72, AFDi do dia 1 = 36, clamp em Op2 e LA em cadeia")
    void scenarioA() {
        // Recalculado: AFDf = Op1 + LA anterior limitada a CAD × F (36); DH = 36 − AFDf a partir
        // do dia 2; recomendação TR = 1 exige DH >= 2; LA = IM + DH quando recomendado.
        List<Expected> rows = List.of(
                new Expected("4.00", "36.00", "32.00", "4.00", "4.00", true, "0.6666666667"),
                new Expected("5.00", "32.00", "31.00", "5.00", "5.00", true, "0.8333333333"),
                new Expected("6.00", "31.00", "32.00", "4.00", "9.00", true, "0.6666666667"),
                new Expected("5.00", "32.00", "36.00", "0.00", "0.00", false, "0"),
                new Expected("8.00", "36.00", "28.00", "8.00", "20.00", true, "1.3333333333"),
                new Expected("4.00", "28.00", "36.00", "0.00", "0.00", false, "0"),
                new Expected("12.00", "36.00", "24.00", "12.00", "12.00", true, "2.0000000000"));

        runChain(SCENARIO_A_DAYS, rows, "0.50", "72");
    }

    @Test
    @DisplayName("Cenário A: horas apresentadas com 4 casas (0,6667; 1,3333; 2,0000)")
    void scenarioAPresentedHours() {
        // Dia 5 (AFDi 36, LA anterior 0) e dia 7 (AFDi 36, LA anterior 0) do cenário A
        WaterBalanceInputs day5 = inputs(SCENARIO_A_DAYS.get(4), "0.50", "6", bd("36"));
        WaterBalanceInputs day7 = inputs(SCENARIO_A_DAYS.get(6), "0.50", "6", bd("36"));

        assertThat(PresentationRounding.operatingTime(calculator.calculate(day5).operatingTimeHours()).hours())
                .isEqualByComparingTo("1.3333");
        assertThat(PresentationRounding.operatingTime(calculator.calculate(day7).operatingTimeHours()).hours())
                .isEqualByComparingTo("2.0000");
    }

    @Test
    @DisplayName("Cenário B: F = 0,90; dia 1 chuvoso limita AFDf a AFDi e não há recomendação")
    void scenarioB() {
        List<Day> days = List.of(
                new Day("5.00", "20", "0"),
                new Day("5.00", "0", "0"));
        List<Expected> rows = List.of(
                // Op1 = 64,80 + 20 − 4 = 80,80 > AFDi → AFDf = 64,80 (clamp), DH = 0
                new Expected("4.00", "64.80", "64.80", "0.00", "0.00", false, "0"),
                // Op1 = 64,80 − 4 = 60,80 ≤ Op2 → AFDf = 60,80; DH = 4 ≥ 2 (TR = 1) → recomenda
                new Expected("4.00", "64.80", "60.80", "4.00", "4.00", true, "0.6666666667"));

        runChain(days, rows, "0.90", "72");

        WaterBalanceResult day1 = calculator.calculate(inputs(days.get(0), "0.90", "6", null));
        // O clamp garante AFDf <= CAD × F: a AFDf nunca ultrapassa o teto do turno
        assertThat(day1.afdFinal()).isLessThan(day1.cad());
        assertThat(day1.afdFinal()).isEqualByComparingTo(day1.afdInitial());
    }

    @ParameterizedTest(name = "Cenário C: I = {0}, taxa = {1} -> {2} h, {3} min totais")
    @CsvSource({
            "12,  6, 2.0000, 120, 2, 0",
            "7,   6, 1.1667, 70,  1, 10",
            "2.5, 4, 0.6250, 38,  0, 38",
            "2,   6, 0.3333, 20,  0, 20"
    })
    void scenarioC(String deficit, String rate, String hours, int totalMinutes, int wholeHours, int minutes) {
        // Dia 2 de um plano (AFDi = 30, CAD × F = 36): ETP = 20 gera ETc = 16 e Op1 = 14 + P.
        // DH = 36 − (14 + P) = 22 − P, então P = 22 − DH produz exatamente o DH desejado
        // (P e ETP ficam com no máximo 2 casas decimais; DH >= 2 com TR = 1 recomenda).
        BigDecimal precipitation = bd("22").subtract(bd(deficit));
        Day day = new Day("20", precipitation.toPlainString(), "0");
        WaterBalanceInputs in = inputs(day, "0.50", rate, bd("30"));

        WaterBalanceResult r = calculator.calculate(in);

        assertThat(r.waterDeficit()).isEqualByComparingTo(deficit);
        assertThat(r.recommended()).isTrue();
        OperatingTimeView view = PresentationRounding.operatingTime(r.operatingTimeHours());
        assertThat(view.hours()).isEqualByComparingTo(hours);
        assertThat(view.wholeHours() * 60 + view.minutes()).isEqualTo(totalMinutes);
        assertThat(view.wholeHours()).isEqualTo(wholeHours);
        assertThat(view.minutes()).isEqualTo(minutes);
    }

    @Test
    @DisplayName("Cenário C: 2,5 mm a 4 mm/h dá 37,5 min, que viram 38 por HALF_UP")
    void scenarioCHalfUpMinutes() {
        BigDecimal hours = new BigDecimal("2.5").divide(bd("4"));
        assertThat(hours).isEqualByComparingTo("0.625");
        OperatingTimeView view = PresentationRounding.operatingTime(hours);
        assertThat(view.wholeHours()).isZero();
        assertThat(view.minutes()).isEqualTo(38);
    }

    @ParameterizedTest(name = "Cenário C: DH abaixo do limiar ({0}) gera 0 h 00 min")
    @CsvSource({"0", "1", "1.99"})
    void scenarioCBelowThreshold(String deficit) {
        // Dia 2 (AFDi = 30, CAD × F = 36), ETP 20, LA anterior 0. O clamp em Op2 mantém
        // AFDf <= 36, então o DH nunca é negativo: 0 <= DH < 2 com TR = 1 não recomenda.
        BigDecimal needed = bd("22").subtract(bd(deficit));
        Day day = new Day("20", needed.toPlainString(), "0");
        WaterBalanceInputs in = inputs(day, "0.50", "6", bd("30"));

        WaterBalanceResult r = calculator.calculate(in);

        assertThat(r.waterDeficit()).isEqualByComparingTo(deficit);
        assertThat(r.recommended()).isFalse();
        assertThat(r.operatingTimeHours()).isEqualByComparingTo("0");
        OperatingTimeView view = PresentationRounding.operatingTime(r.operatingTimeHours());
        assertThat(view.hours()).isEqualByComparingTo("0");
        assertThat(view.wholeHours()).isZero();
        assertThat(view.minutes()).isZero();
    }

    @Test
    @DisplayName("Cenário E: ETP do dia 2 corrigida de 6,25 para 7,50 propaga para os dias 3 e 4")
    void scenarioE() {
        List<Day> days = List.of(
                new Day("5.00", "0", "0"),
                new Day("7.50", "0", "0"),
                new Day("7.50", "2", "5"),
                new Day("6.25", "0", "0"));
        List<Expected> rows = List.of(
                new Expected("4.00", "36.00", "32.00", "4.00", "4.00", true, "0.6666666667"),
                new Expected("6.00", "32.00", "30.00", "6.00", "6.00", true, "1.0000000000"),
                new Expected("6.00", "30.00", "32.00", "4.00", "9.00", true, "0.6666666667"),
                new Expected("5.00", "32.00", "36.00", "0.00", "0.00", false, "0"));

        runChain(days, rows, "0.50", "72");
    }
}
