package com.irrigation.presentation.dto;

import java.util.List;

/**
 * Resposta do login (Req 1.2, 4.5): dados do usuário e o novo token CSRF. O token muda no login, porque o
 * identificador da sessão muda.
 */
public record LoginResponse(String username, String fullName, String email, List<String> roles, CsrfResponse csrf) {
}
