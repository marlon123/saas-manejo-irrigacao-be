package com.irrigation.domain.model;

import com.irrigation.domain.exception.BusinessRuleException;
import com.irrigation.domain.model.enums.AccountRole;
import com.irrigation.domain.model.enums.AccountStatus;
import com.irrigation.domain.model.enums.Gender;
import com.irrigation.domain.model.valueobjects.EmailAddress;
import com.irrigation.domain.model.valueobjects.PhoneNumber;
import com.irrigation.domain.model.valueobjects.Username;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Invariantes e transições do agregado de conta (Req 2, 3.7). */
class AccountTest {

    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private static Account pending() {
        return Account.request(UUID.randomUUID(), "Luiz Paulo da Silva Campos",
                EmailAddress.of("luiz@example.com"), PhoneNumber.of("(11) 91234-5678"), Gender.MALE,
                Username.of("luiz.campos"), "{bcrypt}hash");
    }

    private static Account build(String fullName, String hash, AccountStatus status, Set<AccountRole> roles,
                                 Instant decidedAt, UUID decidedBy, String reason) {
        return new Account(UUID.randomUUID(), fullName, EmailAddress.of("luiz@example.com"),
                PhoneNumber.of("11912345678"), Gender.MALE, Username.of("luiz.campos"), hash, status, roles,
                decidedAt, decidedBy, reason);
    }

    @Test
    void requestCreatesPendingAccountWithUserRoleOnly() {
        Account account = pending();

        assertThat(account.getStatus()).isEqualTo(AccountStatus.PENDING);
        assertThat(account.getRoles()).containsExactly(AccountRole.USER);
        assertThat(account.canAuthenticate()).isFalse();
        assertThat(account.holdsEmail()).isTrue();
        assertThat(account.getDecidedAt()).isNull();
    }

    @Test
    void fullNameIsTrimmedAndSpacesCollapsed() {
        Account account = build("  Luiz   Campos ", "h", AccountStatus.PENDING, Set.of(AccountRole.USER),
                null, null, null);
        assertThat(account.getFullName()).isEqualTo("Luiz Campos");
    }

    @Test
    void singleWordOrBlankOrTooLongNameIsRejected() {
        assertThatThrownBy(() -> build("Luiz", "h", AccountStatus.PENDING, Set.of(AccountRole.USER), null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> build("   ", "h", AccountStatus.PENDING, Set.of(AccountRole.USER), null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        String tooLong = "a".repeat(Account.FULL_NAME_MAX_LENGTH) + " b";
        assertThatThrownBy(() -> build(tooLong, "h", AccountStatus.PENDING, Set.of(AccountRole.USER), null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void approveMakesAccountAbleToAuthenticate() {
        Account account = pending();
        UUID admin = UUID.randomUUID();

        account.approve(admin, NOW);

        assertThat(account.getStatus()).isEqualTo(AccountStatus.APPROVED);
        assertThat(account.canAuthenticate()).isTrue();
        assertThat(account.getDecidedAt()).isEqualTo(NOW);
        assertThat(account.getDecidedBy()).isEqualTo(admin);
        assertThat(account.getPasswordHash()).isNotNull();
    }

    @Test
    void rejectDiscardsHashKeepsReasonAndReleasesEmail() {
        Account account = pending();

        account.reject(UUID.randomUUID(), "  dados incompletos ", NOW);

        assertThat(account.getStatus()).isEqualTo(AccountStatus.REJECTED);
        assertThat(account.getPasswordHash()).isNull();
        assertThat(account.getRejectionReason()).isEqualTo("dados incompletos");
        assertThat(account.canAuthenticate()).isFalse();
        assertThat(account.holdsEmail()).isFalse();
    }

    @Test
    void rejectWithBlankReasonStoresNoReason() {
        Account account = pending();
        account.reject(UUID.randomUUID(), "   ", NOW);
        assertThat(account.getRejectionReason()).isNull();
    }

    @Test
    void decidingANonPendingAccountIsABusinessRuleViolation() {
        Account approved = pending();
        approved.approve(UUID.randomUUID(), NOW);
        Account rejected = pending();
        rejected.reject(UUID.randomUUID(), null, NOW);

        assertThatThrownBy(() -> approved.approve(UUID.randomUUID(), NOW)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> approved.reject(UUID.randomUUID(), null, NOW)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> rejected.approve(UUID.randomUUID(), NOW)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> rejected.reject(UUID.randomUUID(), null, NOW)).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void rejectionReasonAboveLimitIsRejected() {
        Account account = pending();
        String tooLong = "x".repeat(Account.REJECTION_REASON_MAX_LENGTH + 1);
        assertThatThrownBy(() -> account.reject(UUID.randomUUID(), tooLong, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void passwordHashIsRequiredUnlessRejected() {
        assertThatThrownBy(() -> build("Luiz Campos", null, AccountStatus.PENDING, Set.of(AccountRole.USER), null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> build("Luiz Campos", " ", AccountStatus.APPROVED, Set.of(AccountRole.USER), NOW, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> build("Luiz Campos", "h", AccountStatus.REJECTED, Set.of(AccountRole.USER), NOW, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> build("Luiz Campos", "h".repeat(Account.PASSWORD_HASH_MAX_LENGTH + 1),
                AccountStatus.PENDING, Set.of(AccountRole.USER), null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void decisionDataMustMatchStatus() {
        assertThatThrownBy(() -> build("Luiz Campos", "h", AccountStatus.PENDING, Set.of(AccountRole.USER), NOW, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> build("Luiz Campos", "h", AccountStatus.APPROVED, Set.of(AccountRole.USER), null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> build("Luiz Campos", "h", AccountStatus.APPROVED, Set.of(AccountRole.USER), NOW, null, "motivo"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rolesAreNeverEmptyAndAdminAlwaysHasUser() {
        assertThatThrownBy(() -> build("Luiz Campos", "h", AccountStatus.PENDING, Set.of(), null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> build("Luiz Campos", "h", AccountStatus.APPROVED, Set.of(AccountRole.ADMIN), NOW, null, null))
                .isInstanceOf(IllegalArgumentException.class);

        Account admin = build("Luiz Campos", "h", AccountStatus.APPROVED,
                Set.of(AccountRole.ADMIN, AccountRole.USER), NOW, null, null);
        assertThat(admin.hasRole(AccountRole.ADMIN)).isTrue();
        assertThat(admin.hasRole(AccountRole.USER)).isTrue();
    }

    @Test
    void administratorFactoryCreatesApprovedAccountWithoutPhoneAndGender() {
        Account admin = Account.administrator(UUID.randomUUID(), "Administrador Agrofluxo",
                EmailAddress.of("adm@example.com"), "{bcrypt}hash", NOW);

        assertThat(admin.getUsername().value()).isEqualTo("agrofluxo_adm");
        assertThat(admin.canAuthenticate()).isTrue();
        assertThat(admin.hasRole(AccountRole.ADMIN)).isTrue();
        assertThat(admin.hasRole(AccountRole.USER)).isTrue();
        assertThat(admin.getPhone()).isNull();
        assertThat(admin.getGender()).isNull();
    }

    @Test
    void phoneAndGenderAreRequiredForNonAdminAccounts() {
        assertThatThrownBy(() -> new Account(UUID.randomUUID(), "Luiz Campos", EmailAddress.of("l@example.com"), null,
                Gender.MALE, Username.of("luiz.campos"), "h", AccountStatus.PENDING, Set.of(AccountRole.USER), null,
                null, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Account(UUID.randomUUID(), "Luiz Campos", EmailAddress.of("l@example.com"),
                PhoneNumber.of("11912345678"), null, Username.of("luiz.campos"), "h", AccountStatus.PENDING,
                Set.of(AccountRole.USER), null, null, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void replacePasswordHashOnlyForApprovedAccountsAndKeepsTheOldHashOnError() {
        Account admin = Account.administrator(UUID.randomUUID(), "Administrador Agrofluxo",
                EmailAddress.of("adm@example.com"), "{bcrypt}antigo", NOW);

        admin.replacePasswordHash("{bcrypt}novo");
        assertThat(admin.getPasswordHash()).isEqualTo("{bcrypt}novo");

        assertThatThrownBy(() -> admin.replacePasswordHash(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThat(admin.getPasswordHash()).isEqualTo("{bcrypt}novo");
        assertThatThrownBy(() -> pending().replacePasswordHash("{bcrypt}x")).isInstanceOf(BusinessRuleException.class);
    }}
