package com.irrigation.application.service;

import com.irrigation.application.auth.PasswordHasher;
import com.irrigation.domain.exception.DuplicateEmailException;
import com.irrigation.domain.exception.DuplicateUsernameException;
import com.irrigation.domain.model.Account;
import com.irrigation.domain.model.valueobjects.EmailAddress;
import com.irrigation.domain.model.valueobjects.PasswordPolicy;
import com.irrigation.domain.model.valueobjects.Username;
import com.irrigation.domain.repository.AccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/**
 * Provisiona o primeiro administrador {@code agrofluxo_adm} na inicialização (Req 2.10 e 6).
 *
 * <ul>
 *   <li>Conta inexistente: cria com {@code APPROVED}, {@code ADMIN} e {@code USER}, a partir do email e da
 *       senha informados. Faltando um dos dois ou sendo inválido, falha com mensagem clara.</li>
 *   <li>Conta existente: não altera nada (senha, email, situação, papéis) e ignora as variáveis. A execução
 *       repetida é idempotente.</li>
 *   <li>Exceção: {@code passwordReset = true} troca só a senha de uma conta existente, e o fato é registrado
 *       em log sem a senha (Req 6.4).</li>
 * </ul>
 *
 * <p>Nenhuma mensagem nem log traz a senha ou o email completo.
 */
@Service
public class AdminBootstrapService {

    /** Nomes das variáveis de ambiente, citados nas mensagens de erro. */
    public static final String EMAIL_VARIABLE = "AGROFLUXO_ADMIN_EMAIL";
    public static final String PASSWORD_VARIABLE = "AGROFLUXO_ADMIN_PASSWORD";
    public static final String RESET_VARIABLE = "AGROFLUXO_ADMIN_PASSWORD_RESET";

    static final String ADMIN_FULL_NAME = "Administrador Agrofluxo";

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapService.class);

    /** Entrada do procedimento; os valores vêm das variáveis de ambiente (nulos ou em branco se ausentes). */
    public record Command(String email, String password, boolean passwordReset) {
    }

    public enum Outcome {
        CREATED,
        ALREADY_EXISTS,
        PASSWORD_RESET
    }

    private final AccountRepository accounts;
    private final PasswordHasher passwordHasher;
    private final Clock clock;

    public AdminBootstrapService(AccountRepository accounts, PasswordHasher passwordHasher, Clock clock) {
        this.accounts = accounts;
        this.passwordHasher = passwordHasher;
        this.clock = clock;
    }

    @Transactional
    public Outcome bootstrap(Command command) {
        Optional<Account> existing = accounts.findByUsername(Username.RESERVED_ADMIN);
        if (existing.isEmpty()) {
            return create(command);
        }
        if (!command.passwordReset()) {
            log.info("Conta {} já existe; variáveis do administrador ignoradas", Username.RESERVED_ADMIN);
            return Outcome.ALREADY_EXISTS;
        }
        return resetPassword(existing.get(), command);
    }

    private Outcome create(Command command) {
        EmailAddress email = requireEmail(command.email());
        requirePassword(command.password());
        Account admin = Account.administrator(UUID.randomUUID(), ADMIN_FULL_NAME, email,
                passwordHasher.hash(command.password()), clock.instant());
        try {
            accounts.save(admin);
        } catch (DuplicateUsernameException e) {
            // outra instância criou a conta no mesmo instante: nada a fazer
            log.info("Conta {} criada por outra instância", Username.RESERVED_ADMIN);
            return Outcome.ALREADY_EXISTS;
        } catch (DuplicateEmailException e) {
            throw new AdminBootstrapException(
                    EMAIL_VARIABLE + " já pertence a outra conta (solicitação pendente ou conta aprovada)");
        }
        log.info("Conta {} criada na inicialização", Username.RESERVED_ADMIN);
        return Outcome.CREATED;
    }

    private Outcome resetPassword(Account admin, Command command) {
        requirePassword(command.password());
        admin.replacePasswordHash(passwordHasher.hash(command.password()));
        accounts.save(admin);
        log.warn("Senha da conta {} redefinida por {}=true. Remova a variável após esta inicialização",
                Username.RESERVED_ADMIN, RESET_VARIABLE);
        return Outcome.PASSWORD_RESET;
    }

    private static EmailAddress requireEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new AdminBootstrapException(
                    "Defina " + EMAIL_VARIABLE + " para criar a conta do administrador (a conta ainda não existe)");
        }
        try {
            return EmailAddress.of(email);
        } catch (IllegalArgumentException e) {
            throw new AdminBootstrapException(EMAIL_VARIABLE + " é inválido: " + e.getMessage());
        }
    }

    private static void requirePassword(String password) {
        if (password == null || password.isBlank()) {
            throw new AdminBootstrapException("Defina " + PASSWORD_VARIABLE + " para criar ou redefinir a senha do "
                    + "administrador");
        }
        if (!PasswordPolicy.isValid(password)) {
            throw new AdminBootstrapException(PASSWORD_VARIABLE + " é inválida: deve ter de "
                    + PasswordPolicy.MIN_BYTES + " a " + PasswordPolicy.MAX_BYTES + " bytes em UTF-8");
        }
    }
}
