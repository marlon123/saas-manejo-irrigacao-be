package com.irrigation.application.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * Propriedades de segurança por ambiente ({@code app.security.*}), Req 4 e 5.4.
 *
 * @param requireHttps  exige HTTPS e envia HSTS; {@code false} só no perfil {@code dev} (Req 4.4)
 * @param trustedProxy  confia em {@code X-Forwarded-For} para descobrir o IP do cliente (Req 5.4)
 * @param cors          origens permitidas (Req 4.2)
 * @param loginThrottle limites de tentativas de login (Req 5.4)
 */
@ConfigurationProperties(prefix = "app.security")
public record SecurityProperties(
        @DefaultValue("true") boolean requireHttps,
        @DefaultValue("false") boolean trustedProxy,
        @DefaultValue Cors cors,
        @DefaultValue LoginThrottle loginThrottle) {

    /**
     * @param allowedOrigins origens exatas permitidas; vazio não libera nenhuma. Curinga é recusado na inicialização
     * @param maxAge         tempo de cache do preflight
     */
    public record Cors(@DefaultValue List<String> allowedOrigins, @DefaultValue("1h") Duration maxAge) {

        public Cors {
            allowedOrigins = allowedOrigins == null ? List.of()
                    : allowedOrigins.stream().map(String::strip).filter(o -> !o.isEmpty()).toList();
            for (String origin : allowedOrigins) {
                if (origin.contains("*")) {
                    throw new IllegalArgumentException(
                            "app.security.cors.allowed-origins não aceita curinga (*) com credenciais: " + origin);
                }
            }
        }
    }

    /**
     * Valores iniciais: 5 falhas por par identificador + IP e 20 por IP em 15 minutos, bloqueio de 15 minutos.
     */
    public record LoginThrottle(
            @DefaultValue("5") int maxFailuresPerIdentifierAndIp,
            @DefaultValue("20") int maxFailuresPerIp,
            @DefaultValue("15m") Duration window,
            @DefaultValue("15m") Duration blockDuration) {

        public LoginThrottle {
            if (maxFailuresPerIdentifierAndIp < 1 || maxFailuresPerIp < 1) {
                throw new IllegalArgumentException("app.security.login-throttle: os limites devem ser maiores que zero");
            }
            if (window == null || window.isZero() || window.isNegative()
                    || blockDuration == null || blockDuration.isZero() || blockDuration.isNegative()) {
                throw new IllegalArgumentException(
                        "app.security.login-throttle: janela e duração do bloqueio devem ser positivas");
            }
        }
    }
}
