package com.irrigation.domain.exception;

/**
 * Lançada quando já existe solicitação pendente ou conta aprovada com o mesmo email (Req 2.9).
 * Solicitações rejeitadas não contam.
 */
public class DuplicateEmailException extends ConflictException {

    public DuplicateEmailException(String message, Throwable cause) {
        super(message, cause);
    }
}
