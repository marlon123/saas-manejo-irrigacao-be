package com.irrigation.presentation.dto;

/**
 * Corpo opcional da rejeição.
 *
 * @param reason motivo, opcional, até 500 caracteres
 */
public record RejectAccessRequestRequest(String reason) {
}
