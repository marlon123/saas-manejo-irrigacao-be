package com.irrigation.support;

import com.irrigation.application.auth.CurrentUser;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/** Fornece o {@link CurrentUser} do usuário comum padrão aos testes de camada web que importam serviços reais. */
@TestConfiguration(proxyBeanMethods = false)
public class TestCurrentUserConfig {

    @Bean
    CurrentUser currentUser() {
        return TestUsers.currentUser();
    }
}