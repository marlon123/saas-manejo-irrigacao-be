package com.irrigation.presentation.dto;

import java.util.List;

/**
 * Dados mínimos do usuário autenticado (Req 1.2, 1.7). {@code roles} sem o prefixo {@code ROLE_}, por exemplo
 * {@code ["USER", "ADMIN"]}; o frontend o usa para decidir se mostra a tela de administração.
 */
public record CurrentUserResponse(String username, String fullName, String email, List<String> roles) {
}
