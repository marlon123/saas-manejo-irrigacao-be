package com.irrigation.domain.waterbalance;

import com.irrigation.domain.model.valueobjects.ManualIrrigationDepth;
import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.BulkDensity;
import com.irrigation.domain.model.valueobjects.EtpDepth;
import com.irrigation.domain.model.valueobjects.GravimetricWaterContent;
import com.irrigation.domain.model.valueobjects.CycleDay;
import com.irrigation.domain.model.valueobjects.Kc;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.domain.model.valueobjects.PrecipitationDepth;
import com.irrigation.domain.model.valueobjects.RootDepth;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.Tuple;

import java.math.BigDecimal;

/**
 * Geradores jqwik compartilhados dos testes de propriedade do balanço hídrico.
 * Produzem apenas entradas válidas, com as escalas permitidas e valores nas bordas das faixas.
 */
public final class WaterBalanceArbitraries {

    private WaterBalanceArbitraries() {
    }

    /** Decimal entre 0 e 1000 (inclusive), escala 2, com bordas frequentes. */
    static Arbitrary<BigDecimal> depthMm() {
        Arbitrary<BigDecimal> any = Arbitraries.bigDecimals()
                .between(BigDecimal.ZERO, new BigDecimal("1000")).ofScale(2);
        return Arbitraries.frequencyOf(
                net.jqwik.api.Tuple.of(8, any),
                net.jqwik.api.Tuple.of(1, Arbitraries.of(
                        new BigDecimal("0"), new BigDecimal("0.01"), new BigDecimal("1000.00"))));
    }

    /** KC no intervalo (0, 2,0], escala 2. */
    static Arbitrary<BigDecimal> kc() {
        return Arbitraries.integers().between(1, 200).map(i -> BigDecimal.valueOf(i, 2));
    }

    /** F no intervalo (0, 1], escala 2. */
    static Arbitrary<BigDecimal> availabilityFactor() {
        return Arbitraries.integers().between(1, 100).map(i -> BigDecimal.valueOf(i, 2));
    }

    /** Taxa de aplicação em (0, 500], escala 4. */
    public static Arbitrary<BigDecimal> sprinklerRate() {
        return Arbitraries.integers().between(1, 5_000_000).map(i -> BigDecimal.valueOf(i, 4));
    }

    /** TR de 1 a 10. */
    static Arbitrary<Integer> tr() {
        return Arbitraries.integers().between(1, 10);
    }

    /**
     * Contexto do ciclo válido: {@code cycleDay} de 1 a 60 e TR de 1 a 10.
     */
    static Arbitrary<CycleContext> cycleContext() {
        return Combinators.combine(Arbitraries.integers().between(1, 60), tr())
                .as((day, tr) -> new CycleContext(new CycleDay(day), new MinIrrigationInterval(tr)));
    }

    /** Contexto do primeiro dia do primeiro plano: {@code cycleDay = 1}. */
    static Arbitrary<CycleContext> firstDayContext() {
        return tr().map(tr -> new CycleContext(new CycleDay(1), new MinIrrigationInterval(tr)));
    }

    /** LA do dia anterior (mm), escala 2; zero quando o contexto é o primeiro dia do turno. */
    static Arbitrary<BigDecimal> previousDayAppliedDepth(CycleContext context) {
        if (context.cycleDay().value() == 1) {
            return Arbitraries.just(BigDecimal.ZERO);
        }
        return depthMm();
    }

    /** Entradas válidas do calculador, para primeiro dia ou dia seguinte (AFDf anterior arbitrária). */
    public static Arbitrary<WaterBalanceInputs> inputs(boolean firstDay) {
        Arbitrary<BigDecimal> previousAfdFinal = Arbitraries.bigDecimals()
                .between(new BigDecimal("-5000"), new BigDecimal("5000")).ofScale(10);
        Arbitrary<net.jqwik.api.Tuple.Tuple2<CycleContext, BigDecimal>> contextAndLa =
                (firstDay ? firstDayContext() : cycleContext())
                        .flatMap(ctx -> previousDayAppliedDepth(ctx)
                                .map(la -> net.jqwik.api.Tuple.of(ctx, la)));
        return Combinators.combine(
                        depthMm(), depthMm(), depthMm(), kc(), availabilityFactor(), sprinklerRate(),
                        previousAfdFinal, contextAndLa)
                .as((etp, p, im, kc, f, rate, prev, t) -> new WaterBalanceInputs(
                        new EtpDepth(etp),
                        new PrecipitationDepth(p),
                        new ManualIrrigationDepth(im),
                        new GravimetricWaterContent(new BigDecimal("30")),
                        new GravimetricWaterContent(new BigDecimal("15")),
                        new BulkDensity(new BigDecimal("1.2")),
                        new RootDepth(new BigDecimal("400")),
                        new Kc(kc),
                        new AvailabilityFactor(f),
                        new SprinklerRate(rate),
                        firstDay,
                        firstDay ? null : prev,
                        t.get2(),
                        t.get1()));
    }
}
