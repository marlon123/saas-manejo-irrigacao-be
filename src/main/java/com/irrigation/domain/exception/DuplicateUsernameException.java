package com.irrigation.domain.exception;

/**
 * Lançada quando o nome de usuário já está em uso, por exemplo numa corrida entre duas solicitações
 * que geraram o mesmo nome. Quem grava a conta tenta de novo com o próximo sufixo livre (Req 2.5).
 */
public class DuplicateUsernameException extends ConflictException {

    public DuplicateUsernameException(String message, Throwable cause) {
        super(message, cause);
    }
}
