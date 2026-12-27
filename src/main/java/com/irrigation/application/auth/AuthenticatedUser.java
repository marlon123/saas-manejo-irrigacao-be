package com.irrigation.application.auth;

import java.util.Set;
import java.util.UUID;

/**
 * Dados mínimos do usuário autenticado (Req 1.2, 1.7). Nunca inclui senha, hash nem telefone.
 *
 * @param id       identificador da conta; é o proprietário dos dados de negócio (Req 3.2)
 * @param roles    papéis sem o prefixo {@code ROLE_}, por exemplo {@code USER} e {@code ADMIN}
 */
public record AuthenticatedUser(UUID id, String username, String fullName, String email, Set<String> roles) {
}
