package com.irrigation.infrastructure.config;

import com.irrigation.IrrigationApplication;
import com.irrigation.application.service.AdminBootstrapService;
import com.irrigation.application.service.AdminBootstrapService.Command;
import com.irrigation.application.service.AdminBootstrapService.Outcome;
import com.irrigation.domain.model.Account;
import com.irrigation.domain.model.enums.AccountRole;
import com.irrigation.domain.model.enums.AccountStatus;
import com.irrigation.domain.repository.AccountRepository;
import com.irrigation.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/** Provisionamento do administrador contra o PostgreSQL real e na inicialização da aplicação (Req 6). */
class AdminBootstrapIntegrationTest extends PostgresIntegrationTest {

    @Override
    protected boolean seedTestAccounts() {
        return false;
    }

    @Autowired
    AdminBootstrapService service;
    @Autowired
    AccountRepository accounts;
    @Autowired
    PasswordEncoder passwordEncoder;

    @Test
    void createsTheAdminWithAnEncodedPasswordAndIsIdempotent() {
        assertThat(service.bootstrap(new Command("admin@example.com", "senha-secreta-1", false)))
                .isEqualTo(Outcome.CREATED);

        Account admin = accounts.findByUsername("agrofluxo_adm").orElseThrow();
        assertThat(admin.getStatus()).isEqualTo(AccountStatus.APPROVED);
        assertThat(admin.getRoles()).containsExactlyInAnyOrder(AccountRole.ADMIN, AccountRole.USER);
        assertThat(admin.getPasswordHash()).startsWith("{bcrypt}").doesNotContain("senha-secreta-1");
        assertThat(passwordEncoder.matches("senha-secreta-1", admin.getPasswordHash())).isTrue();
        assertThat(admin.getPhone()).isNull();
        assertThat(admin.getGender()).isNull();

        assertThat(service.bootstrap(new Command("outro@example.com", "outra-senha-9", false)))
                .isEqualTo(Outcome.ALREADY_EXISTS);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounts", Integer.class)).isEqualTo(1);
        Account again = accounts.findByUsername("agrofluxo_adm").orElseThrow();
        assertThat(again.getPasswordHash()).isEqualTo(admin.getPasswordHash());
        assertThat(again.getEmail().value()).isEqualTo("admin@example.com");
    }

    @Test
    void explicitResetReplacesThePassword() {
        service.bootstrap(new Command("admin@example.com", "senha-secreta-1", false));

        assertThat(service.bootstrap(new Command(null, "nova-senha-longa-7", true))).isEqualTo(Outcome.PASSWORD_RESET);

        Account admin = accounts.findByUsername("agrofluxo_adm").orElseThrow();
        assertThat(passwordEncoder.matches("nova-senha-longa-7", admin.getPasswordHash())).isTrue();
        assertThat(passwordEncoder.matches("senha-secreta-1", admin.getPasswordHash())).isFalse();
        assertThat(admin.getEmail().value()).isEqualTo("admin@example.com");
    }

    /** A aplicação sobe criando o administrador a partir das propriedades e não o recria na segunda subida. */
    @Test
    void startupCreatesTheAdminOnceAndSecondStartupKeepsIt() {
        String url = freshDatabase("bootstrap_ok");

        try (ConfigurableApplicationContext first = start(url, "--app.admin.email=admin@example.com",
                "--app.admin.password=senha-secreta-1")) {
            assertThat(first).isNotNull();
        }
        JdbcTemplate other = new JdbcTemplate(new DriverManagerDataSource(url, POSTGRES.getUsername(),
                POSTGRES.getPassword()));
        String hash = other.queryForObject("SELECT password_hash FROM accounts WHERE username = 'agrofluxo_adm'",
                String.class);

        try (ConfigurableApplicationContext second = start(url, "--app.admin.email=",
                "--app.admin.password=")) {
            assertThat(second).isNotNull();
        }
        assertThat(other.queryForObject("SELECT count(*) FROM accounts", Integer.class)).isEqualTo(1);
        assertThat(other.queryForObject("SELECT password_hash FROM accounts", String.class)).isEqualTo(hash);
    }

    @Test
    void startupFailsClearlyWhenTheVariablesAreMissingAndTheAdminDoesNotExist() {
        String url = freshDatabase("bootstrap_missing");

        Throwable failure = catchThrowable(() -> start(url, "--app.admin.email=", "--app.admin.password=").close());

        assertThat(failure).as("a inicialização deveria falhar").isNotNull();
        assertThat(messagesOf(failure)).contains("AGROFLUXO_ADMIN_EMAIL");
    }

    @Test
    void startupFailureDoesNotLeakThePassword() {
        String url = freshDatabase("bootstrap_short");

        Throwable failure = catchThrowable(() -> start(url, "--app.admin.email=admin@example.com",
                "--app.admin.password=curta12").close());

        assertThat(failure).isNotNull();
        assertThat(messagesOf(failure)).contains("AGROFLUXO_ADMIN_PASSWORD").doesNotContain("curta12");
    }

    private String freshDatabase(String name) {
        jdbc.execute("DROP DATABASE IF EXISTS " + name);
        jdbc.execute("CREATE DATABASE " + name);
        return POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + name);
    }

    private ConfigurableApplicationContext start(String url, String... extraArgs) {
        List<String> args = new ArrayList<>(List.of(
                "--spring.datasource.url=" + url,
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword()));
        args.addAll(List.of(extraArgs));
        return new SpringApplicationBuilder(IrrigationApplication.class)
                .web(WebApplicationType.NONE)
                .run(args.toArray(String[]::new));
    }

    private static String messagesOf(Throwable t) {
        List<String> messages = new ArrayList<>();
        for (Throwable cause = t; cause != null; cause = cause.getCause()) {
            messages.add(String.valueOf(cause.getMessage()));
        }
        return String.join("\n", messages);
    }
}
