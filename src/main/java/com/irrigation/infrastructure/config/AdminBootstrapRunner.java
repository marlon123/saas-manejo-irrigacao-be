package com.irrigation.infrastructure.config;

import com.irrigation.application.service.AdminBootstrapService;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Provisiona o administrador na inicialização (Req 6), depois do Flyway e antes de o servidor web
 * aceitar requisições. Qualquer falha impede a aplicação de iniciar.
 *
 * <p>Lê as variáveis {@code AGROFLUXO_ADMIN_EMAIL}, {@code AGROFLUXO_ADMIN_PASSWORD} e
 * {@code AGROFLUXO_ADMIN_PASSWORD_RESET}, sem valor padrão (a ausência vira texto vazio). Os testes de
 * integração fornecem as propriedades {@code app.admin.*}.
 */
@Component
public class AdminBootstrapRunner implements SmartInitializingSingleton {

    private final AdminBootstrapService bootstrap;
    private final String email;
    private final String password;
    private final boolean passwordReset;

    public AdminBootstrapRunner(
            AdminBootstrapService bootstrap,
            @Value("${app.admin.email:}") String email,
            @Value("${app.admin.password:}") String password,
            @Value("${app.admin.password-reset:false}") boolean passwordReset) {
        this.bootstrap = bootstrap;
        this.email = email;
        this.password = password;
        this.passwordReset = passwordReset;
    }

    @Override
    public void afterSingletonsInstantiated() {
        bootstrap.bootstrap(new AdminBootstrapService.Command(email, password, passwordReset));
    }
}
