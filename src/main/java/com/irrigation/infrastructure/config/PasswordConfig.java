package com.irrigation.infrastructure.config;

import com.irrigation.application.auth.PasswordHasher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Codificação de senhas (Req 1.5): {@code DelegatingPasswordEncoder}, com BCrypt por padrão. O prefixo
 * {@code {bcrypt}} no hash permite trocar o algoritmo no futuro sem invalidar os hashes antigos.
 */
@Configuration(proxyBeanMethods = false)
public class PasswordConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    PasswordHasher passwordHasher(PasswordEncoder passwordEncoder) {
        return passwordEncoder::encode;
    }
}
