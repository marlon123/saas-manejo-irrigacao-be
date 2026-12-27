package com.irrigation.application.service;

import com.irrigation.application.auth.PasswordHasher;
import com.irrigation.application.service.AdminBootstrapService.Command;
import com.irrigation.application.service.AdminBootstrapService.Outcome;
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
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Provisionamento do administrador (Req 2.10, 6.1 a 6.4). */
class AdminBootstrapServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");
    private static final String PASSWORD = "senha-secreta-1";

    private final FakeAccounts accounts = new FakeAccounts();
    private final PasswordHasher hasher = raw -> "{bcrypt}hash-de-" + raw.length();
    private final AdminBootstrapService service =
            new AdminBootstrapService(accounts, hasher, Clock.fixed(NOW, ZoneOffset.UTC));

    private Outcome run(String email, String password, boolean reset) {
        return service.bootstrap(new Command(email, password, reset));
    }

    @Test
    void createsApprovedAdminWithBothRoles() {
        assertThat(run(" Admin@Example.com ", PASSWORD, false)).isEqualTo(Outcome.CREATED);

        Account admin = accounts.byUsername("agrofluxo_adm");
        assertThat(admin.getStatus()).isEqualTo(AccountStatus.APPROVED);
        assertThat(admin.getRoles()).containsExactlyInAnyOrder(AccountRole.ADMIN, AccountRole.USER);
        assertThat(admin.getEmail().value()).isEqualTo("admin@example.com");
        assertThat(admin.getPasswordHash()).startsWith("{bcrypt}").doesNotContain(PASSWORD);
        assertThat(admin.getDecidedAt()).isEqualTo(NOW);
        assertThat(admin.getPhone()).isNull();
        assertThat(admin.getGender()).isNull();
    }

    @Test
    void repeatedRunIsIdempotentAndIgnoresNewVariables() {
        run("admin@example.com", PASSWORD, false);
        Account before = accounts.byUsername("agrofluxo_adm");
        String hashBefore = before.getPasswordHash();

        assertThat(run("outro@example.com", "outra-senha-9", false)).isEqualTo(Outcome.ALREADY_EXISTS);
        assertThat(run(null, null, false)).isEqualTo(Outcome.ALREADY_EXISTS);
        assertThat(run("", "", false)).isEqualTo(Outcome.ALREADY_EXISTS);

        assertThat(accounts.saved).hasSize(1);
        Account after = accounts.byUsername("agrofluxo_adm");
        assertThat(after.getEmail().value()).isEqualTo("admin@example.com");
        assertThat(after.getPasswordHash()).isEqualTo(hashBefore);
        assertThat(after.getStatus()).isEqualTo(AccountStatus.APPROVED);
        assertThat(after.getRoles()).containsExactlyInAnyOrder(AccountRole.ADMIN, AccountRole.USER);
    }

    @Test
    void existingAccountIsNotOverwrittenEvenIfItIsNotAnAdminAnymore() {
        accounts.saved.add(new Account(UUID.randomUUID(), "Fulano de Tal", EmailAddress.of("fulano@example.com"),
                PhoneNumber.of("11912345678"), Gender.MALE, Username.of("agrofluxo_adm"), "{bcrypt}x",
                AccountStatus.APPROVED, java.util.Set.of(AccountRole.USER), NOW, null, null));

        assertThat(run("admin@example.com", PASSWORD, false)).isEqualTo(Outcome.ALREADY_EXISTS);

        assertThat(accounts.byUsername("agrofluxo_adm").getPasswordHash()).isEqualTo("{bcrypt}x");
        assertThat(accounts.byUsername("agrofluxo_adm").getRoles()).containsExactly(AccountRole.USER);
    }

    @Test
    void missingOrBlankEmailFailsWithTheVariableName() {
        for (String email : new String[] {null, "", "   "}) {
            assertThatThrownBy(() -> run(email, PASSWORD, false))
                    .isInstanceOf(AdminBootstrapException.class)
                    .hasMessageContaining("AGROFLUXO_ADMIN_EMAIL");
        }
        assertThat(accounts.saved).isEmpty();
    }

    @Test
    void invalidEmailFailsWithTheVariableName() {
        assertThatThrownBy(() -> run("sem-arroba", PASSWORD, false))
                .isInstanceOf(AdminBootstrapException.class)
                .hasMessageContaining("AGROFLUXO_ADMIN_EMAIL");
    }

    @Test
    void missingPasswordFailsWithTheVariableName() {
        for (String password : new String[] {null, "", "   "}) {
            assertThatThrownBy(() -> run("admin@example.com", password, false))
                    .isInstanceOf(AdminBootstrapException.class)
                    .hasMessageContaining("AGROFLUXO_ADMIN_PASSWORD");
        }
        assertThat(accounts.saved).isEmpty();
    }

    @Test
    void invalidPasswordFailsWithoutRevealingIt() {
        String tooShort = "curta12";
        String tooLong = "x".repeat(73);

        assertThatThrownBy(() -> run("admin@example.com", tooShort, false))
                .isInstanceOf(AdminBootstrapException.class)
                .hasMessageContaining("AGROFLUXO_ADMIN_PASSWORD")
                .hasMessageNotContaining(tooShort);
        assertThatThrownBy(() -> run("admin@example.com", tooLong, false))
                .isInstanceOf(AdminBootstrapException.class)
                .hasMessageNotContaining(tooLong);
        assertThat(accounts.saved).isEmpty();
    }

    @Test
    void emailHeldByAnotherAccountFailsClearly() {
        accounts.saved.add(Account.request(UUID.randomUUID(), "Fulano de Tal", EmailAddress.of("admin@example.com"),
                PhoneNumber.of("11912345678"), Gender.MALE, Username.of("fulano.tal"), "{bcrypt}x"));

        assertThatThrownBy(() -> run("admin@example.com", PASSWORD, false))
                .isInstanceOf(AdminBootstrapException.class)
                .hasMessageContaining("AGROFLUXO_ADMIN_EMAIL");
    }

    @Test
    void creationLostToAnotherInstanceIsNotAnError() {
        accounts.raceOnSave = true;

        assertThat(run("admin@example.com", PASSWORD, false)).isEqualTo(Outcome.ALREADY_EXISTS);
    }

    @Test
    void resetReplacesOnlyThePasswordHash() {
        run("admin@example.com", PASSWORD, false);
        String hashBefore = accounts.byUsername("agrofluxo_adm").getPasswordHash();

        assertThat(run("ignorado@example.com", "nova-senha-longa-7", true)).isEqualTo(Outcome.PASSWORD_RESET);

        Account after = accounts.byUsername("agrofluxo_adm");
        assertThat(after.getPasswordHash()).isNotEqualTo(hashBefore).startsWith("{bcrypt}");
        assertThat(after.getEmail().value()).isEqualTo("admin@example.com");
        assertThat(after.getStatus()).isEqualTo(AccountStatus.APPROVED);
        assertThat(after.getRoles()).containsExactlyInAnyOrder(AccountRole.ADMIN, AccountRole.USER);
    }

    @Test
    void resetWithoutAValidPasswordFailsAndKeepsTheOldHash() {
        run("admin@example.com", PASSWORD, false);
        String hashBefore = accounts.byUsername("agrofluxo_adm").getPasswordHash();

        assertThatThrownBy(() -> run("admin@example.com", "", true)).isInstanceOf(AdminBootstrapException.class);
        assertThatThrownBy(() -> run("admin@example.com", "curta", true)).isInstanceOf(AdminBootstrapException.class);

        assertThat(accounts.byUsername("agrofluxo_adm").getPasswordHash()).isEqualTo(hashBefore);
    }

    @Test
    void resetFlagWithoutAnExistingAccountJustCreatesIt() {
        assertThat(run("admin@example.com", PASSWORD, true)).isEqualTo(Outcome.CREATED);
    }

    private static final class FakeAccounts implements AccountRepository {

        final List<Account> saved = new ArrayList<>();
        boolean raceOnSave;

        Account byUsername(String username) {
            return findByUsername(username).orElseThrow();
        }

        @Override
        public Account save(Account account) {
            if (raceOnSave) {
                throw new DuplicateUsernameException("corrida", null);
            }
            if (account.holdsEmail() && saved.stream().anyMatch(a -> a != account && a.holdsEmail()
                    && a.getEmail().equals(account.getEmail()))) {
                throw new DuplicateEmailException("email", null);
            }
            if (!saved.contains(account)) {
                saved.add(account);
            }
            return account;
        }

        @Override
        public Optional<Account> findById(UUID id) {
            return saved.stream().filter(a -> a.getId().equals(id)).findFirst();
        }

        @Override
        public Optional<Account> findByUsername(String username) {
            return saved.stream().filter(a -> a.getUsername().value().equals(username)).findFirst();
        }

        @Override
        public Optional<Account> findHoldingEmail(String email) {
            return saved.stream().filter(a -> a.holdsEmail() && a.getEmail().value().equals(email)).findFirst();
        }

        @Override
        public boolean existsByUsername(String username) {
            return findByUsername(username).isPresent();
        }

        @Override
        public boolean existsHoldingEmail(String email) {
            return findHoldingEmail(email).isPresent();
        }

        @Override
        public List<Account> findAllByStatus(com.irrigation.domain.model.enums.AccountStatus status,
                                             com.irrigation.domain.repository.PageRequest pageRequest) {
            return saved.stream().filter(a -> status == null || a.getStatus() == status).toList();
        }

        @Override
        public long countByStatus(com.irrigation.domain.model.enums.AccountStatus status) {
            return saved.stream().filter(a -> status == null || a.getStatus() == status).count();
        }
    }
}
