package com.irrigation.domain.waterbalance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Seleciona a configuração do pivô central a partir do déficit hídrico (DH).
 *
 * <p>Componente de domínio puro, sem Spring, JPA ou relógio. O DH é arredondado a 1 casa
 * ({@code HALF_UP}) em uma única etapa sobre o valor exato, e a lâmina de cada linha também é
 * arredondada a 1 casa só para a comparação. Os valores devolvidos são os da tabela, sem cálculo,
 * interpolação nem arredondamento.
 */
public final class PivotTimingCalculator {

    /** Escala usada na comparação entre o DH e a lâmina da tabela. */
    public static final int COMPARISON_SCALE = 1;

    private final PivotDepthTable table;

    public PivotTimingCalculator(PivotDepthTable table) {
        this.table = Objects.requireNonNull(table, "table não pode ser nula");
    }

    /**
     * Escolhe a primeira configuração cuja lâmina cobre o DH. Se nenhuma cobrir, devolve a
     * configuração máxima com status {@link PivotTimingStatus#REIRRIGATION_REQUIRED}.
     *
     * @param waterDeficit DH em mm, maior que zero
     * @throws NullPointerException     se {@code waterDeficit} for nulo
     * @throws IllegalArgumentException se {@code waterDeficit} for menor ou igual a zero
     */
    public PivotTimingResult select(BigDecimal waterDeficit) {
        Objects.requireNonNull(waterDeficit, "waterDeficit não pode ser nulo");
        if (waterDeficit.signum() <= 0) {
            throw new IllegalArgumentException(
                    "waterDeficit deve ser maior que zero: " + waterDeficit);
        }
        BigDecimal roundedDh = waterDeficit.setScale(COMPARISON_SCALE, RoundingMode.HALF_UP);
        for (PivotConfiguration row : table.rows()) {
            if (row.depthMm().setScale(COMPARISON_SCALE, RoundingMode.HALF_UP)
                            .compareTo(roundedDh)
                    >= 0) {
                return new PivotTimingResult(PivotTimingStatus.CONFIGURATION_FOUND, row);
            }
        }
        return new PivotTimingResult(PivotTimingStatus.REIRRIGATION_REQUIRED, table.max());
    }
}
