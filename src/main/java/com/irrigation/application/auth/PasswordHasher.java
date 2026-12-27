package com.irrigation.application.auth;

/**
 * Porta para codificar senhas antes de gravar (Req 1.5). A aplicação não depende do Spring Security:
 * a infraestrutura entrega a implementação (hash adaptativo, BCrypt por padrão).
 */
public interface PasswordHasher {

    /** Devolve o hash da senha. Nunca guarda nem registra a senha em texto puro. */
    String hash(String rawPassword);
}
