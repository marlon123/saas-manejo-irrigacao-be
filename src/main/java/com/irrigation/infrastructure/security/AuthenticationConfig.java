package com.irrigation.infrastructure.security;

import com.irrigation.application.auth.CurrentUser;
import com.irrigation.application.auth.LoginAttemptLimiter;
import com.irrigation.application.auth.SecurityProperties;
import com.irrigation.domain.repository.AccountRepository;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;

/**
 * Peças de autenticação: carga da conta, verificação da senha e limitador de tentativas (Req 1, 5.4).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SecurityProperties.class)
public class AuthenticationConfig {

    @Bean
    UserDetailsService userDetailsService(AccountRepository accounts) {
        return new AccountUserDetailsService(accounts);
    }

    /**
     * O {@link DaoAuthenticationProvider} compara um hash fictício quando a conta não existe, e converte
     * "conta não encontrada" em credenciais inválidas (comportamento padrão, mantido de propósito).
     */
    @Bean
    AuthenticationManager authenticationManager(UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        provider.setHideUserNotFoundExceptions(true);
        return new ProviderManager(provider);
    }

    @Bean
    LoginAttemptLimiter loginAttemptLimiter(SecurityProperties properties, Clock clock) {
        return new LoginAttemptLimiter(properties.loginThrottle(), clock);
    }

    @Bean
    CurrentUser currentUser() {
        return new SecurityContextCurrentUser();
    }
}
