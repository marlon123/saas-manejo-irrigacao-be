package com.irrigation.domain.waterbalance;

/**
 * Situação do tempo de volta do pivô central para o dia.
 */
public enum PivotTimingStatus {
    /** Existe uma configuração da tabela que atende ao déficit hídrico. */
    CONFIGURATION_FOUND,
    /** O déficit excede a lâmina máxima da tabela; usa-se a configuração máxima e é preciso reirrigar. */
    REIRRIGATION_REQUIRED
}
