package com.irrigation.presentation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Credenciais de login (Req 1.2).
 *
 * @param identifier email ou nome de usuário, sem diferenciar maiúsculas de minúsculas
 * @param password   senha em texto puro; nunca registrada em log nem devolvida
 */
public record LoginRequest(
        @NotBlank(message = "é obrigatório")
        @Size(max = 254, message = "deve ter no máximo 254 caracteres")
        String identifier,

        @NotBlank(message = "é obrigatória")
        @Size(max = 200, message = "deve ter no máximo 200 caracteres")
        String password) {

    /** Evita que a senha apareça se o objeto for impresso por engano. */
    @Override
    public String toString() {
        return "LoginRequest[identifier=" + identifier + ", password=***]";
    }
}
