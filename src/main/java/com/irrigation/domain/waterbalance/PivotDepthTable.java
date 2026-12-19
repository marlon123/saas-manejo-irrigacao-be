package com.irrigation.domain.waterbalance;

import com.irrigation.domain.model.valueobjects.DecimalPlaces;
import java.math.BigDecimal;
import java.util.List;

/**
 * Tabela fixa de configurações do pivô central. É a única classe que contém os 19 valores.
 * A tabela é imutável e suas invariantes são validadas na construção.
 */
public final class PivotDepthTable {

    private final List<PivotConfiguration> rows;

    private PivotDepthTable(List<PivotConfiguration> rows) {
        this.rows = rows;
    }

    /** Tabela padrão com as 19 linhas do Requisito 1.2. */
    public static PivotDepthTable standard() {
        return of(List.of(
                row(100, "2.2", "7.44"),
                row(95, "2.3", "7.83"),
                row(90, "2.4", "8.27"),
                row(85, "2.6", "8.75"),
                row(80, "2.8", "9.30"),
                row(75, "2.9", "9.92"),
                row(70, "3.1", "10.63"),
                row(65, "3.4", "11.45"),
                row(60, "3.7", "12.40"),
                row(55, "4.0", "13.53"),
                row(50, "4.4", "14.88"),
                row(45, "4.9", "16.53"),
                row(40, "5.5", "18.60"),
                row(35, "6.3", "21.26"),
                row(30, "7.3", "24.80"),
                row(25, "8.8", "29.76"),
                row(20, "11.0", "37.20"),
                row(15, "14.7", "49.60"),
                row(10, "22.0", "74.40")));
    }

    /**
     * Cria a tabela validando as invariantes.
     *
     * @throws IllegalStateException se a lista for nula ou vazia, se a velocidade não for
     *     estritamente decrescente, se lâmina ou tempo não forem estritamente crescentes, se algum
     *     valor não for maior que zero ou se a lâmina tiver mais de 1 casa decimal
     */
    public static PivotDepthTable of(List<PivotConfiguration> rows) {
        if (rows == null || rows.isEmpty()) {
            throw new IllegalStateException("A tabela do pivô não pode ser vazia");
        }
        PivotConfiguration previous = null;
        int index = 0;
        for (PivotConfiguration current : rows) {
            if (current == null) {
                throw new IllegalStateException("Linha nula na tabela do pivô (índice " + index + ")");
            }
            if (current.speedPercent() <= 0
                    || current.depthMm().signum() <= 0
                    || current.lapTimeHours().signum() <= 0) {
                throw new IllegalStateException(
                        "Valores da tabela do pivô devem ser maiores que zero (índice " + index + ")");
            }
            if (DecimalPlaces.exceeds(current.depthMm(), 1)) {
                throw new IllegalStateException(
                        "Lâmina com mais de 1 casa decimal na tabela do pivô (índice " + index + ")");
            }
            if (previous != null) {
                if (current.speedPercent() >= previous.speedPercent()) {
                    throw new IllegalStateException(
                            "Velocidade deve ser estritamente decrescente (índice " + index + ")");
                }
                if (current.depthMm().compareTo(previous.depthMm()) <= 0) {
                    throw new IllegalStateException(
                            "Lâmina deve ser estritamente crescente (índice " + index + ")");
                }
                if (current.lapTimeHours().compareTo(previous.lapTimeHours()) <= 0) {
                    throw new IllegalStateException(
                            "Tempo de volta deve ser estritamente crescente (índice " + index + ")");
                }
            }
            previous = current;
            index++;
        }
        return new PivotDepthTable(List.copyOf(rows));
    }

    /** Linhas da tabela, em lista imutável. */
    public List<PivotConfiguration> rows() {
        return rows;
    }

    /** Última linha da tabela (configuração máxima). */
    public PivotConfiguration max() {
        return rows.get(rows.size() - 1);
    }

    private static PivotConfiguration row(int speed, String depth, String lapTime) {
        return new PivotConfiguration(speed, new BigDecimal(depth), new BigDecimal(lapTime));
    }
}
