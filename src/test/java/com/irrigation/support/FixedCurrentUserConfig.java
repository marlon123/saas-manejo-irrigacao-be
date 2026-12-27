package com.irrigation.support;

import com.irrigation.application.auth.CurrentUser;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Substitui o {@link CurrentUser} da aplicação por um fixo em {@link TestUsers#USER}. Serve aos testes que chamam
 * os serviços direto, inclusive de outras threads (testes de concorrência), onde não há contexto de segurança da
 * requisição. Não mexe no {@code SecurityContextHolder}, que é compartilhado por todos os testes da JVM.
 */
@TestConfiguration(proxyBeanMethods = false)
public class FixedCurrentUserConfig {

    @Bean
    @Primary
    CurrentUser fixedCurrentUser() {
        return TestUsers.currentUser();
    }
}