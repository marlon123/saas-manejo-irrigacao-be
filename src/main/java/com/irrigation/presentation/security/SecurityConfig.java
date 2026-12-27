package com.irrigation.presentation.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.irrigation.application.auth.SecurityProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

import static org.springframework.security.web.util.matcher.AntPathRequestMatcher.antMatcher;

/**
 * Cadeia de segurança (Req 1, 3.1, 4, 5): sessão, CSRF por cabeçalho com token na sessão, CORS por origem
 * explícita, HTTPS fora do {@code dev}, respostas de erro em Problem Details e {@code denyAll} por padrão.
 *
 * <ul>
 *   <li>públicas: login, solicitação de acesso, token CSRF, logout, {@code GET /api/v1/health} e
 *       {@code GET /actuator/health}; OpenAPI só quando ativada (perfil {@code dev});</li>
 *   <li>{@code ROLE_ADMIN}: {@code /api/v1/admin/**}; {@code ROLE_USER}: o restante de {@code /api/v1/**};</li>
 *   <li>{@code GET /api/v1/auth/me}: qualquer usuário autenticado; todo o resto: negado.</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    public static final String CSRF_HEADER = "X-CSRF-TOKEN";

    @Bean
    CsrfTokenRepository csrfTokenRepository() {
        HttpSessionCsrfTokenRepository repository = new HttpSessionCsrfTokenRepository();
        repository.setHeaderName(CSRF_HEADER);
        return repository;
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    ProblemSecurityHandlers problemSecurityHandlers(ObjectMapper objectMapper) {
        return new ProblemSecurityHandlers(objectMapper);
    }

    @Bean
    ClientIpResolver clientIpResolver(SecurityProperties properties) {
        return new ClientIpResolver(properties.trustedProxy());
    }

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            CsrfTokenRepository csrfTokenRepository,
            SecurityContextRepository securityContextRepository,
            ProblemSecurityHandlers problemHandlers,
            CorsConfigurationSource corsConfigurationSource,
            SecurityProperties properties,
            @Value("${springdoc.api-docs.enabled:false}") boolean openApiPublic) throws Exception {

        http
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(cache -> cache.disable())
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfTokenRepository)
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
                .securityContext(context -> context.securityContextRepository(securityContextRepository))
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                        .sessionFixation(fixation -> fixation.changeSessionId()))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(problemHandlers)
                        .accessDeniedHandler(problemHandlers))
                .authorizeHttpRequests(requests -> {
                    requests.requestMatchers(antMatcher(HttpMethod.OPTIONS, "/**")).permitAll();
                    requests.requestMatchers(
                            antMatcher(HttpMethod.POST, "/api/v1/auth/login"),
                            antMatcher(HttpMethod.POST, "/api/v1/auth/logout"),
                            antMatcher(HttpMethod.POST, "/api/v1/auth/access-requests"),
                            antMatcher(HttpMethod.GET, "/api/v1/auth/csrf"),
                            antMatcher(HttpMethod.GET, "/api/v1/health"),
                            antMatcher(HttpMethod.GET, "/actuator/health")).permitAll();
                    if (openApiPublic) {
                        requests.requestMatchers(
                                antMatcher(HttpMethod.GET, "/v3/api-docs/**"),
                                antMatcher(HttpMethod.GET, "/swagger-ui.html"),
                                antMatcher(HttpMethod.GET, "/swagger-ui/**")).permitAll();
                    }
                    requests.requestMatchers(antMatcher(HttpMethod.GET, "/api/v1/auth/me")).authenticated();
                    requests.requestMatchers(antMatcher("/api/v1/admin/**")).hasRole("ADMIN");
                    requests.requestMatchers(antMatcher("/api/v1/**")).hasRole("USER");
                    requests.anyRequest().denyAll();
                });

        if (properties.requireHttps()) {
            http.requiresChannel(channel -> channel.anyRequest().requiresSecure());
        } else {
            http.headers(headers -> headers.httpStrictTransportSecurity(hsts -> hsts.disable()));
        }
        // X-Content-Type-Options, X-Frame-Options e Cache-Control: no-store seguem os padrões do Spring Security.
        return http.build();
    }

    /**
     * CORS só para as origens configuradas, com credenciais (Req 4.2). Sem origem configurada, nenhuma é liberada.
     * O curinga é recusado na leitura das propriedades.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource(SecurityProperties properties) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(properties.cors().allowedOrigins());
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Content-Type", CSRF_HEADER));
        configuration.setExposedHeaders(List.of("Retry-After"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(properties.cors().maxAge());
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
