package com.irrigation.domain.waterbalance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Calculador puro do balanço hídrico de um dia. Sem estado, sem relógio, sem banco e sem framework.
 *
 * <p>Fórmulas (requirements.md, seção 4, e spec water-balance-tr-interval-rule), todas em
 * {@link BigDecimal} exato:
 * <ul>
 *   <li>{@code ETc = KC × ETP}</li>
 *   <li>{@code CAD = 0,01 × (CC − PMP) × D × Z}</li>
 *   <li>{@code AFDi = CAD × F} no primeiro dia do primeiro plano; nos demais, a AFDf do dia anterior</li>
 *   <li>{@code AFDf = AFDi + (P + IM − ETc)}, sem limitar nem truncar</li>
 *   <li>{@code DH = AFDi − AFDf} no {@code cycleDay = 1}; {@code DH = (CAD × F) − AFDf} a partir do
 *       {@code cycleDay = 2}. Com sinal, sem arredondamento</li>
 *   <li>{@code recommended = (DH > 0) E (não é o primeiro dia do primeiro plano) E
 *       (daysSinceReference >= TR)}</li>
 *   <li>{@code Operating_Time = DH ÷ Sprinkler_Rate} (escala 10, {@link RoundingMode#HALF_EVEN})
 *       quando recomendado; zero caso contrário</li>
 * </ul>
 * O IM só entra em AFDf: não é irrigação para a regra do intervalo. ETc, CAD, AFDi, AFDf e DH não são
 * arredondados. A conversão de apresentação não fica aqui.
 *
 * <p>Nesta fase o componente do DH em {@link WaterBalanceResult} ainda se chama {@code idealIrrigation}
 * e o do IM em {@link WaterBalanceInputs}, {@code appliedIrrigation}; a renomeação é da Fase 9.
 *
 * (Req 7.1, 8.1 a 8.3, 8.5, 8.6, 9.1 a 9.6, 10.1, 10.2, 15.1 a 15.3, 15.9, 15.10)
 */
public final class WaterBalanceCalculator {

    /** Identificador da metodologia do balanço hídrico. */
    public static final String METHODOLOGY_ID = "WATER_BALANCE_AFD";

    /** Versão da metodologia do balanço hídrico. */
    public static final String METHODOLOGY_VERSION = "2.0";

    /** Escala do tempo de funcionamento em horas. */
    static final int OPERATING_TIME_SCALE = 10;

    private static final BigDecimal ONE_HUNDREDTH = new BigDecimal("0.01");

    /**
     * Calcula o balanço hídrico de um dia.
     *
     * @throws IllegalArgumentException se o contexto do ciclo for nulo (entrada legada não é recalculada)
     *                                  ou se o divisor da taxa de aplicação for zero
     */
    public WaterBalanceResult calculate(WaterBalanceInputs in) {
        Objects.requireNonNull(in, "As entradas não podem ser nulas");
        CycleContext context = in.cycleContext();
        if (context == null) {
            throw new IllegalArgumentException("O contexto do ciclo é obrigatório para calcular o balanço");
        }

        BigDecimal etc = in.kc().value().multiply(in.etp().value());

        BigDecimal cad = ONE_HUNDREDTH
                .multiply(in.fieldCapacity().value().subtract(in.permanentWiltingPoint().value()))
                .multiply(in.bulkDensity().value())
                .multiply(in.rootDepth().value());

        BigDecimal cadTimesF = cad.multiply(in.availabilityFactor().value());

        BigDecimal afdInitial = in.firstDayOfFirstPlan() ? cadTimesF : in.previousAfdFinal();

        BigDecimal afdFinal = afdInitial.add(
                in.precipitation().value().add(in.appliedIrrigation().value()).subtract(etc));

        // DH: no dia 1 do plano mede-se a partir da AFDi; a partir do dia 2, a partir de CAD × F.
        BigDecimal waterDeficit = context.cycleDay().value() == 1
                ? afdInitial.subtract(afdFinal)
                : cadTimesF.subtract(afdFinal);

        boolean positive = waterDeficit.signum() > 0;
        boolean blocked = positive
                && !in.firstDayOfFirstPlan()
                && context.daysSinceReference() < context.minIrrigationInterval().value();
        boolean recommended = positive && !in.firstDayOfFirstPlan() && !blocked;

        BigDecimal operatingTime = recommended
                ? divide(waterDeficit, in.sprinklerRate().value())
                : BigDecimal.ZERO.setScale(OPERATING_TIME_SCALE);

        NoRecommendationReason reason = null;
        if (in.firstDayOfFirstPlan()) {
            reason = NoRecommendationReason.FIRST_DAY_OF_FIRST_CYCLE;
        } else if (blocked) {
            reason = NoRecommendationReason.MIN_IRRIGATION_INTERVAL_NOT_REACHED;
        }

        return new WaterBalanceResult(
                etc, cad, afdInitial, afdFinal, waterDeficit, recommended, reason, operatingTime);
    }

    private static BigDecimal divide(BigDecimal dividend, BigDecimal divisor) {
        if (divisor.signum() == 0) {
            throw new IllegalArgumentException("divisor inválido");
        }
        return dividend.divide(divisor, OPERATING_TIME_SCALE, RoundingMode.HALF_EVEN);
    }
}
