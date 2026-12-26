package com.irrigation.domain.model.enums;

/**
 * Situação de uma conta (Req 2). Só {@link #APPROVED} autentica.
 */
public enum AccountStatus {
    PENDING,
    APPROVED,
    REJECTED
}
