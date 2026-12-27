package com.irrigation.infrastructure.persistence;

import com.irrigation.application.service.PendingAccountRegistrar;
import com.irrigation.application.service.PendingAccountRegistrar.Outcome;
import com.irrigation.domain.exception.DuplicateEmailException;
import com.irrigation.domain.exception.DuplicateUsernameException;
import com.irrigation.domain.model.Account;
import com.irrigation.domain.model.enums.AccountRole;
import com.irrigation.domain.model.enums.AccountStatus;
import com.irrigation.domain.model.enums.Gender;
import com.irrigation.domain.model.valueobjects.EmailAddress;
import com.irrigation.domain.model.valueobjects.PhoneNumber;
import com.irrigation.domain.model.valueobjects.Username;
import com.irrigation.domain.repository.AccountRepository;
import com.irrigation.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Migração V14 e repositório de contas contra o PostgreSQL real (Req 2.1 a 2.5, 2.9). */
class AccountPersistenceIntegrationTest extends PostgresIntegrationTest {

    @Override
    protected boolean seedTestAccounts() {
        return false;
    }

    @Autowired
    AccountRepository accounts;
    @Autowired
    PendingAccountRegistrar registrar;

    private static Account pending(String username, String email) {
        return Account.request(UUID.randomUUID(), "Luiz Paulo da Silva Campos", EmailAddress.of(email),
                PhoneNumber.of("(11) 91234-5678"), Gender.MALE, Username.of(username), "{bcrypt}hash");
    }

    @Test
    void pendingAccountRoundTrips() {
        Account account = pending("luiz.campos", "luiz@example.com");
        accounts.save(account);

        Account loaded = accounts.findById(account.getId()).orElseThrow();

        assertThat(loaded).usingRecursiveComparison().ignoringFields("createdAt").isEqualTo(account);
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(accounts.findByUsername("luiz.campos")).isPresent();
        assertThat(accounts.existsByUsername("luiz.campos")).isTrue();
        assertThat(accounts.existsHoldingEmail("luiz@example.com")).isTrue();
    }

    @Test
    void approvedAdminWithTwoRolesAndDecisionRoundTrips() {
        Account admin = new Account(UUID.randomUUID(), "Administrador Agrofluxo", EmailAddress.of("adm@example.com"),
                PhoneNumber.of("11912345678"), Gender.FEMALE, Username.of(Username.RESERVED_ADMIN), "{bcrypt}hash",
                AccountStatus.APPROVED, Set.of(AccountRole.USER, AccountRole.ADMIN),
                Instant.parse("2026-12-27T12:00:00Z"), null, null);
        accounts.save(admin);

        Account loaded = accounts.findByUsername("agrofluxo_adm").orElseThrow();

        assertThat(loaded.getRoles()).containsExactlyInAnyOrder(AccountRole.USER, AccountRole.ADMIN);
        assertThat(loaded.getDecidedAt()).isEqualTo(Instant.parse("2026-12-27T12:00:00Z"));
        assertThat(loaded.getStatus()).isEqualTo(AccountStatus.APPROVED);
    }

    @Test
    void rejectionStoredWithoutHashAndWithDecisionData() {
        Account account = pending("luiz.campos", "luiz@example.com");
        accounts.save(account);
        UUID adminId = UUID.randomUUID();
        Account admin = new Account(adminId, "Administrador Agrofluxo", EmailAddress.of("adm@example.com"),
                PhoneNumber.of("11912345678"), Gender.FEMALE, Username.of("agrofluxo_adm"), "{bcrypt}hash",
                AccountStatus.APPROVED, Set.of(AccountRole.USER, AccountRole.ADMIN), Instant.now(), null, null);
        accounts.save(admin);

        account.reject(adminId, "dados incompletos", Instant.parse("2026-12-27T13:00:00Z"));
        accounts.save(account);

        Account loaded = accounts.findById(account.getId()).orElseThrow();
        assertThat(loaded.getStatus()).isEqualTo(AccountStatus.REJECTED);
        assertThat(loaded.getPasswordHash()).isNull();
        assertThat(loaded.getRejectionReason()).isEqualTo("dados incompletos");
        assertThat(loaded.getDecidedBy()).isEqualTo(adminId);
        Object hash = jdbc.queryForObject("SELECT password_hash FROM accounts WHERE id = ?", Object.class,
                account.getId());
        assertThat(hash).isNull();
    }

    @Test
    void usernameIsUniqueEvenForRejectedAccounts() {
        Account first = pending("luiz.campos", "a@example.com");
        accounts.save(first);
        Account rejected = new Account(first.getId(), first.getFullName(), first.getEmail(), first.getPhone(),
                first.getGender(), first.getUsername(), null, AccountStatus.REJECTED, first.getRoles(),
                Instant.now(), null, null);
        accounts.save(rejected);

        assertThatThrownBy(() -> accounts.save(pending("luiz.campos", "b@example.com")))
                .isInstanceOf(DuplicateUsernameException.class);
    }

    @Test
    void emailIsUniqueAmongPendingAndApprovedOnly() {
        Account first = pending("luiz.campos", "luiz@example.com");
        accounts.save(first);

        assertThatThrownBy(() -> accounts.save(pending("luiz.campos2", "luiz@example.com")))
                .isInstanceOf(DuplicateEmailException.class);

        Account rejected = new Account(first.getId(), first.getFullName(), first.getEmail(), first.getPhone(),
                first.getGender(), first.getUsername(), null, AccountStatus.REJECTED, first.getRoles(),
                Instant.now(), null, "motivo");
        accounts.save(rejected);

        accounts.save(pending("luiz.campos2", "luiz@example.com"));
        assertThat(accounts.existsHoldingEmail("luiz@example.com")).isTrue();
        assertThat(accounts.findHoldingEmail("luiz@example.com").orElseThrow().getUsername().value())
                .isEqualTo("luiz.campos2");
    }

    @Test
    void databaseRejectsInconsistentRows() {
        UUID id = UUID.randomUUID();
        // PENDING sem hash
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO accounts (id, full_name, email, phone, gender, username, status) "
                        + "VALUES (?, 'A B', 'a@b.com', '11912345678', 'MALE', 'a.b', 'PENDING')", id))
                .isInstanceOf(DataIntegrityViolationException.class);
        // email com maiúsculas e username fora do formato
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO accounts (id, full_name, email, phone, gender, username, password_hash, status) "
                        + "VALUES (?, 'A B', 'A@b.com', '11912345678', 'MALE', 'a.b', 'h', 'PENDING')", id))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO accounts (id, full_name, email, phone, gender, username, password_hash, status) "
                        + "VALUES (?, 'A B', 'a@b.com', '11912345678', 'MALE', 'A.B', 'h', 'PENDING')", id))
                .isInstanceOf(DataIntegrityViolationException.class);
        // sexo e situação inválidos
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO accounts (id, full_name, email, phone, gender, username, password_hash, status) "
                        + "VALUES (?, 'A B', 'a@b.com', '11912345678', 'OTHER', 'a.b', 'h', 'PENDING')", id))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO accounts (id, full_name, email, phone, gender, username, password_hash, status) "
                        + "VALUES (?, 'A B', 'a@b.com', '11912345678', 'MALE', 'a.b', 'h', 'BLOCKED')", id))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void registrarGeneratesSuffixesAgainstTheRealDatabase() {
        assertThat(registrar.register("Luiz Campos", "a@example.com", Gender.MALE, "11912345678", "{bcrypt}h"))
                .isEqualTo(Outcome.CREATED);
        assertThat(registrar.register("Luiz Paulo Campos", "b@example.com", Gender.MALE, "11912345679", "{bcrypt}h"))
                .isEqualTo(Outcome.CREATED);
        assertThat(registrar.register("Luiz Campos", "A@EXAMPLE.com", Gender.MALE, "11912345670", "{bcrypt}h"))
                .isEqualTo(Outcome.EMAIL_ALREADY_REGISTERED);

        assertThat(accounts.findByUsername("luiz.campos")).isPresent();
        assertThat(accounts.findByUsername("luiz.campos2")).isPresent();
        assertThat(accounts.findByUsername("luiz.campos3")).isEmpty();
    }
}
