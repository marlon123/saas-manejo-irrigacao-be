package com.irrigation.presentation.security;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Descobre o IP do cliente para o limitador de tentativas (Req 5.4). Usa o endereço remoto da conexão.
 * Só lê {@code X-Forwarded-For} quando {@code app.security.trusted-proxy=true}; nesse caso usa o último
 * valor da lista, que é o acrescentado pelo proxy confiável (os anteriores vêm do cliente e podem ser forjados).
 */
public class ClientIpResolver {

    private static final int MAX_IP_LENGTH = 64;

    private final boolean trustedProxy;

    public ClientIpResolver(boolean trustedProxy) {
        this.trustedProxy = trustedProxy;
    }

    public String resolve(HttpServletRequest request) {
        if (trustedProxy) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                String[] parts = forwarded.split(",");
                String last = parts[parts.length - 1].strip();
                if (!last.isEmpty()) {
                    return last.length() > MAX_IP_LENGTH ? last.substring(0, MAX_IP_LENGTH) : last;
                }
            }
        }
        String remote = request.getRemoteAddr();
        return remote == null ? "unknown" : remote;
    }
}
