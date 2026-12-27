package com.irrigation.application.service;

import com.irrigation.application.service.PendingAccountRegistrar.Outcome;
import com.irrigation.domain.exception.ConflictException;
import com.irrigation.domain.exception.DuplicateEmailException;
import com.irrigation.domain.exception.DuplicateUsernameException;
import com.irrigation.domain.model.Account;
import com.irrigation.domain.model.enums.AccountStatus;
import com.irrigation.domain.model.enums.Gender;
import com.irrigation.domain.repository.AccountRepository;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Gravação da solicitação pendente: username livre, email repetido e corrida (Req 2.5, 2.6, 2.9). */
class PendingAccountRegistrarTest {

    private final FakeAccounts accounts = new FakeAccounts();
    private final PendingAccountRegistrar registrar = new PendingAccountRegistrar(accounts);

    private Outcome register(String name, String email) {
        return registrar.register(name, email, Gender.MALE, "(11) 91234-5678", "{bcrypt}hash");
    }

    @Test
    void createsPendingAccountWithNormalizedData() {
        assertThat(register("Luiz Paulo da Silva Campos", "  Luiz@Example.com ")).isEqualTo(Outcome.CREATED);

        Account saved = accounts.saved.get(0);
        assertThat(saved.getStatus()).isEqualTo(AccountStatus.PENDING);
        assertThat(saved.getUsername().value()).isEqualTo("luiz.campos");
        assertThat(saved.getEmail().value()).isEqualTo("luiz@example.com");
        assertThat(saved.getPhone().digits()).isEqualTo("11912345678");
    }

    @Test
    void secondPersonWithSameNameGetsSuffixTwo() {
        register("Luiz Campos", "a@example.com");
        register("Luiz Paulo Campos", "b@example.com");

        assertThat(accounts.saved).extracting(a -> a.getUsername().value())
                .containsExactly("luiz.campos", "luiz.campos2");
    }

    @Test
    void duplicateEmailCreatesNothingAndReportsIt() {
        register("Luiz Campos", "a@example.com");

        assertThat(register("Outra Pessoa", "A@Example.com")).isEqualTo(Outcome.EMAIL_ALREADY_REGISTERED);
        assertThat(accounts.saved).hasSize(1);
    }

    @Test
    void emailOfRejectedRequestCanBeUsedAgain() {
        register("Luiz Campos", "a@example.com");
        accounts.saved.get(0).reject(UUID.randomUUID(), null, java.time.Instant.now());

        assertThat(register("Luiz Campos", "a@example.com")).isEqualTo(Outcome.CREATED);
        assertThat(accounts.saved).extracting(a -> a.getUsername().value())
                .containsExactly("luiz.campos", "luiz.campos2");
    }

    @Test
    void retriesWithNextSuffixWhenARaceTakesTheName() {
        accounts.raceOnNextSaves = 2;

        assertThat(register("Luiz Campos", "a@example.com")).isEqualTo(Outcome.CREATED);

        // as duas primeiras gravações perderam a corrida e o nome "roubado" passou a existir
        assertThat(accounts.saved).extracting(a -> a.getUsername().value()).containsExactly("luiz.campos3");
    }

    @Test
    void emailRaceIsReportedAsAlreadyRegistered() {
        accounts.emailRaceOnNextSave = true;

        assertThat(register("Luiz Campos", "a@example.com")).isEqualTo(Outcome.EMAIL_ALREADY_REGISTERED);
        assertThat(accounts.saved).isEmpty();
    }

    @Test
    void givesUpAfterTooManyLostRaces() {
        accounts.raceOnNextSaves = PendingAccountRegistrar.MAX_ATTEMPTS;

        assertThatThrownBy(() -> register("Luiz Campos", "a@example.com")).isInstanceOf(ConflictException.class);
    }

    @Test
    void invalidDataIsRejectedBeforeAnyWrite() {
        assertThatThrownBy(() -> register("Luiz", "a@example.com")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> register("Luiz Campos", "invalido")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> registrar.register("Luiz Campos", "a@example.com", Gender.FEMALE, "123", "h"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(accounts.saved).isEmpty();
    }

    /** Repositório em memória que imita os índices únicos e pode simular corridas. */
    private static final class FakeAccounts implements AccountRepository {

        final List<Account> saved = new ArrayList<>();
        final List<String> stolenUsernames = new ArrayList<>();
        int raceOnNextSaves;
        boolean emailRaceOnNextSave;

        @Override
        public Account save(Account account) {
            if (emailRaceOnNextSave) {
                emailRaceOnNextSave = false;
                throw new DuplicateEmailException("email", null);
            }
            if (raceOnNextSaves > 0) {
                raceOnNextSaves--;
                stolenUsernames.add(account.getUsername().value());
                throw new DuplicateUsernameException("username", null);
            }
            saved.add(account);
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
            return stolenUsernames.contains(username) || findByUsername(username).isPresent();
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
