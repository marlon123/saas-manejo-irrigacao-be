package com.irrigation.presentation.dto;

/**
 * Token CSRF e o nome do cabeçalho que o frontend deve enviar nas requisições que alteram dados (Req 4.5).
 * O frontend guarda o token em memória, nunca em {@code localStorage}.
 */
public record CsrfResponse(String headerName, String token) {
}
