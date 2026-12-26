package com.irrigation.domain.waterbalance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Calculador puro do balanço hídrico de um dia. Sem estado, sem relógio, sem banco e sem framework.
 *
 * <p>Fórmulas (spec afd-final-irrigation-recommendation-correction), todas em
 * {@link BigDecimal} exato:
 * <ul>
 *   <li>{@code ETc = KC × ETP}</li>
 *   <li>{@code CAD = 0,01 × (CC − PMP) × D × Z}</li>
 *   <li>{@code AFDi = CAD × F} no primeiro dia de qualquer plano; nos demais, a AFDf do dia anterior</li>
 *   <li>{@code Op1 = (AFDi + P) − ETP} — a IM não entra em Op1; existe só via LA</li>
 *   <li>{@code Op2 = CAD × F} — F é decimal, sem divisão por 100</li>
 *   <li>{@code Op3 = Op1 + LA(dia anterior)}, com LA anterior = 0 no {@code cycleDay = 1}</li>
 *   <li>{@code AFDf = AFDi se Op1 > AFDi; senão Op1} no {@code cycleDay = 1};
 *       {@code AFDf = Op2 se Op3 > Op2; senão Op3} nos demais dias</li>
 *   <li>{@code DH = AFDi − AFDf} no {@code cycleDay = 1}; {@code DH = (CAD × F) − AFDf} a partir do
 *       {@code cycleDay = 2}. Com sinal, sem arredondamento</li>
 *   <li>{@code recomendado = (TR = 1 e DH >= 2) ou (TR = 2 e DH >= 5) ou DH >= 3 × TR}</li>
 *   <li>{@code LA = IM + DH} quando recomendado; senão 0. A recomendação implica aplicação</li>
 *   <li>{@code Operating_Time = DH ÷ Sprinkler_Rate} (escala 10, {@link RoundingMode#HALF_EVEN})
 *       quando recomendado e com taxa; zero caso contrário (sem taxa, só em plano de pivô central, o serviço
 *       substitui o tempo pelo da tabela do pivô)</li>
 * </ul>
 * O DH é o componente {@code waterDeficit} de {@link WaterBalanceResult} e o IM é o
 * {@code manualIrrigation} de {@link WaterBalanceInputs}.
 *
 * (Req 7.1, 8.1 a 8.3, 8.5, 8.6, 9.1 a 9.6, 10.1, 10.2, 15.1 a 15.3, 15.9, 15.10)
 */
public final class WaterBalanceCalculator {

    /** Identificador da metodologia do balanço hídrico. */
    public static final String METHODOLOGY_ID = "WATER_BALANCE_AFD";

    /**
     * Versão da metodologia do balanço hídrico. Na versão "4.0", em plano de pivô central, o
     * serviço substitui o {@code Operating_Time} pelo tempo calculado a partir da lâmina e da
     * velocidade do pivô. Na versão "5.0", cada plano é uma cadeia independente: o primeiro dia de
     * qualquer plano parte de AFDi = CAD × F, sem usar balanços do plano anterior. Nenhuma fórmula,
     * limiar ou escala deste calculador muda.
     */
    public static final String METHODOLOGY_VERSION = "5.0";

    /** Escala do tempo de funcionamento em horas. */
    static final int OPERATING_TIME_SCALE = 10;

    private static final BigDecimal ONE_HUNDREDTH = new BigDecimal("0.01");

    /** Limiar de DH para TR = 1 (mm). */
    private static final BigDecimal DH_THRESHOLD_TR1 = new BigDecimal("2");

    /** Limiar de DH para TR = 2 (mm). */
    private static final BigDecimal DH_THRESHOLD_TR2 = new BigDecimal("5");

    /** Fator do limiar geral de DH (3 × TR, mm). */
    private static final BigDecimal THREE_TIMES = new BigDecimal("3");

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

        BigDecimal afdInitial = in.firstDayOfPlan() ? cadTimesF : in.previousAfdFinal();

        // Op1 = (AFDi + P) − ETP. A IM não entra: existe só via LA (Op3).
        BigDecimal op1 = afdInitial.add(in.precipitation().value()).subtract(etc);

        // Op2 = CAD × F. F é decimal: sem divisão por 100.
        BigDecimal op2 = cadTimesF;

        // Op3 = Op1 + LA do dia anterior (zero no cycleDay = 1, garantido pelas entradas).
        BigDecimal op3 = op1.add(in.previousDayAppliedDepth());

        boolean firstDayOfTurno = context.cycleDay().value() == 1;
        BigDecimal afdFinal = firstDayOfTurno
                ? (op1.compareTo(afdInitial) > 0 ? afdInitial : op1)
                : (op3.compareTo(op2) > 0 ? op2 : op3);

        // DH: no dia 1 do plano mede-se a partir da AFDi; a partir do dia 2, a partir de CAD × F.
        // Fórmula preservada da metodologia anterior, sem arredondamento.
        BigDecimal waterDeficit = firstDayOfTurno
                ? afdInitial.subtract(afdFinal)
                : cadTimesF.subtract(afdFinal);

        // Recomendação: apenas TR e DH; >= inclusivos. Sem bloqueio de primeiro dia.
        int tr = context.minIrrigationInterval().value();
        boolean recommended = switch (tr) {
            case 1 -> waterDeficit.compareTo(DH_THRESHOLD_TR1) >= 0;
            case 2 -> waterDeficit.compareTo(DH_THRESHOLD_TR2) >= 0;
            default -> waterDeficit.compareTo(THREE_TIMES.multiply(BigDecimal.valueOf(tr))) >= 0;
        };

        // LA = IM + DH quando recomendado (a recomendação implica aplicação); senão 0.
        BigDecimal appliedDepth = recommended
                ? in.manualIrrigation().value().add(waterDeficit)
                : BigDecimal.ZERO;

        // Sem taxa (plano de pivô central), o tempo fica zero aqui e o serviço o substitui pelo tempo de volta.
        BigDecimal operatingTime = recommended && in.sprinklerRate() != null
                ? divide(waterDeficit, in.sprinklerRate().value())
                : BigDecimal.ZERO.setScale(OPERATING_TIME_SCALE);

        // Sem motivo de ausência: a nova regra não define enumeração para "abaixo do limiar".
        return new WaterBalanceResult(
                etc, cad, afdInitial, afdFinal, waterDeficit, appliedDepth, recommended,
                null, operatingTime);
    }

    private static BigDecimal divide(BigDecimal dividend, BigDecimal divisor) {
        if (divisor.signum() == 0) {
            throw new IllegalArgumentException("divisor inválido");
        }
        return dividend.divide(divisor, OPERATING_TIME_SCALE, RoundingMode.HALF_EVEN);
    }
}
