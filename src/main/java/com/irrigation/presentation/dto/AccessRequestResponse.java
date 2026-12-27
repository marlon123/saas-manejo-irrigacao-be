package com.irrigation.presentation.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Solicitação de acesso vista pelo administrador. Nunca traz hash nem senha. O telefone está presente para o
 * administrador avisar a pessoa da decisão (o sistema não envia email).
 *
 * @param gender {@code Masculino}, {@code Feminino} ou nulo (conta sem esse dado, como o administrador inicial)
 * @param status {@code PENDING}, {@code APPROVED} ou {@code REJECTED}
 */
public record AccessRequestResponse(
        UUID id,
        String fullName,
        String email,
        String phone,
        String gender,
        String username,
        String status,
        Instant createdAt,
        Instant decidedAt,
        String rejectionReason) {
}
