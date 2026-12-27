package com.irrigation.support;

import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcBuilderCustomizer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

/**
 * Faz toda chamada do {@code MockMvc} injetado nos testes de integração já autenticada como
 * {@link TestUsers#USER} e com token CSRF válido (Req 7.1). Os testes só mudam a forma de chamar: os valores
 * esperados são os mesmos de antes da autenticação. Para outro usuário numa chamada, use
 * {@code .with(user(TestUsers.ADMIN))}. Os testes de segurança que precisam de requisições anônimas
 * montam o próprio {@code MockMvc} (veja {@code SecurityTestSupport}).
 */
@TestConfiguration(proxyBeanMethods = false)
public class AuthenticatedMockMvcConfig {

    @Bean
    MockMvcBuilderCustomizer authenticatedByDefault() {
        return builder -> builder.defaultRequest(
                MockMvcRequestBuilders.get("/").with(user(TestUsers.USER)).with(csrf()));
    }
}
