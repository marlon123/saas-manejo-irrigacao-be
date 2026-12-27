package com.irrigation.presentation.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Solicitação pública de acesso (Req 2.1). Todos os campos são validados pelo domínio, e cada erro sai no
 * campo certo de {@code violations[]}.
 *
 * @param fullName nome e sobrenome, até 150 caracteres
 * @param email    email em formato válido
 * @param gender   {@code Masculino} ou {@code Feminino}
 * @param phone    telefone brasileiro com DDD (10 ou 11 dígitos), com ou sem máscara e prefixo +55
 * @param password de 8 a 72 bytes em UTF-8
 */
public record AccessRequestRequest(
        String fullName,
        String email,
        @Schema(allowableValues = {"Masculino", "Feminino"}) String gender,
        String phone,
        @Schema(format = "password", minLength = 8) String password) {

    /** Evita que a senha apareça se o objeto for impresso por engano. */
    @Override
    public String toString() {
        return "AccessRequestRequest[password=***]";
    }
}
