package com.irrigation.domain.model;

import com.irrigation.domain.exception.BusinessRuleException;
import com.irrigation.domain.model.enums.AccountRole;
import com.irrigation.domain.model.enums.AccountStatus;
import com.irrigation.domain.model.enums.Gender;
import com.irrigation.domain.model.valueobjects.EmailAddress;
import com.irrigation.domain.model.valueobjects.PhoneNumber;
import com.irrigation.domain.model.valueobjects.Username;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Aggregate root de conta e solicitação de acesso (Req 2). Invariantes aplicados na construção.
 *
 * <ul>
 *   <li>{@code PENDING}: sem dados de decisão e com hash de senha;</li>
 *   <li>{@code APPROVED}: com hash de senha e data da decisão;</li>
 *   <li>{@code REJECTED}: sem hash de senha (é descartado), com data da decisão e motivo opcional;</li>
 *   <li>papéis nunca vazios, e {@code ADMIN} sempre acompanhado de {@code USER} (Req 3.7).</li>
 * </ul>
 *
 * <p>Não guarda senha em texto puro: recebe o hash já calculado.
 */
public class Account {

    public static final int FULL_NAME_MAX_LENGTH = 150;
    public static final int PASSWORD_HASH_MAX_LENGTH = 255;
    public static final int REJECTION_REASON_MAX_LENGTH = 500;

    private final UUID id;
    private final String fullName;
    private final EmailAddress email;
    private final PhoneNumber phone;
    private final Gender gender;
    private final Username username;
    private final Set<AccountRole> roles;
    private AccountStatus status;
    private String passwordHash;
    private Instant decidedAt;
    private UUID decidedBy;
    private String rejectionReason;

    /** Construtor completo, usado também para reconstituir a conta do banco. */
    public Account(
            UUID id,
            String fullName,
            EmailAddress email,
            PhoneNumber phone,
            Gender gender,
            Username username,
            String passwordHash,
            AccountStatus status,
            Set<AccountRole> roles,
            Instant decidedAt,
            UUID decidedBy,
            String rejectionReason) {

        this.id = Objects.requireNonNull(id, "id não pode ser nulo");
        this.fullName = requireFullName(fullName);
        this.email = Objects.requireNonNull(email, "email é obrigatório");
        this.phone = Objects.requireNonNull(phone, "telefone é obrigatório");
        this.gender = Objects.requireNonNull(gender, "sexo é obrigatório");
        this.username = Objects.requireNonNull(username, "nome de usuário é obrigatório");
        this.status = Objects.requireNonNull(status, "situação é obrigatória");
        this.roles = requireRoles(roles);
        this.passwordHash = passwordHash;
        this.decidedAt = decidedAt;
        this.decidedBy = decidedBy;
        this.rejectionReason = blankToNull(rejectionReason);
        checkConsistency();
    }

    /** Nova solicitação de acesso: {@code PENDING}, só com o papel {@code USER}. */
    public static Account request(
            UUID id,
            String fullName,
            EmailAddress email,
            PhoneNumber phone,
            Gender gender,
            Username username,
            String passwordHash) {
        return new Account(id, fullName, email, phone, gender, username, passwordHash,
                AccountStatus.PENDING, Set.of(AccountRole.USER), null, null, null);
    }

    /** Aprova uma solicitação pendente. Qualquer outra situação é regra de negócio violada (422, Req 2.8). */
    public void approve(UUID decidedBy, Instant decidedAt) {
        requirePending();
        this.status = AccountStatus.APPROVED;
        this.decidedBy = decidedBy;
        this.decidedAt = Objects.requireNonNull(decidedAt, "data da decisão é obrigatória");
    }

    /** Rejeita uma solicitação pendente, com motivo opcional, e descarta o hash da senha (Req 2.7). */
    public void reject(UUID decidedBy, String reason, Instant decidedAt) {
        requirePending();
        this.status = AccountStatus.REJECTED;
        this.passwordHash = null;
        this.decidedBy = decidedBy;
        this.decidedAt = Objects.requireNonNull(decidedAt, "data da decisão é obrigatória");
        this.rejectionReason = blankToNull(reason);
        checkConsistency();
    }

    /** Só contas aprovadas autenticam. */
    public boolean canAuthenticate() {
        return status == AccountStatus.APPROVED;
    }

    /** A unicidade de email vale só entre pendentes e aprovadas (Req 2.9). */
    public boolean holdsEmail() {
        return status != AccountStatus.REJECTED;
    }

    public boolean hasRole(AccountRole role) {
        return roles.contains(role);
    }

    private void requirePending() {
        if (status != AccountStatus.PENDING) {
            throw new BusinessRuleException("A solicitação não está pendente");
        }
    }

    private void checkConsistency() {
        if (rejectionReason != null && rejectionReason.length() > REJECTION_REASON_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "motivo da rejeição deve ter no máximo " + REJECTION_REASON_MAX_LENGTH + " caracteres");
        }
        if (status == AccountStatus.REJECTED) {
            if (passwordHash != null) {
                throw new IllegalArgumentException("conta rejeitada não pode ter hash de senha");
            }
        } else {
            if (passwordHash == null || passwordHash.isBlank()) {
                throw new IllegalArgumentException("hash de senha é obrigatório");
            }
            if (passwordHash.length() > PASSWORD_HASH_MAX_LENGTH) {
                throw new IllegalArgumentException("hash de senha excede o tamanho máximo");
            }
            if (rejectionReason != null) {
                throw new IllegalArgumentException("só conta rejeitada tem motivo de rejeição");
            }
        }
        if (status == AccountStatus.PENDING) {
            if (decidedAt != null || decidedBy != null) {
                throw new IllegalArgumentException("solicitação pendente não tem dados de decisão");
            }
        } else if (decidedAt == null) {
            throw new IllegalArgumentException("data da decisão é obrigatória");
        }
    }

    private static String requireFullName(String fullName) {
        Objects.requireNonNull(fullName, "nome completo é obrigatório");
        String normalized = fullName.strip().replaceAll("\\s+", " ");
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("nome completo é obrigatório");
        }
        if (normalized.length() > FULL_NAME_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "nome completo deve ter no máximo " + FULL_NAME_MAX_LENGTH + " caracteres");
        }
        if (!normalized.contains(" ")) {
            throw new IllegalArgumentException("nome completo deve ter nome e sobrenome");
        }
        return normalized;
    }

    private static Set<AccountRole> requireRoles(Set<AccountRole> roles) {
        if (roles == null || roles.isEmpty()) {
            throw new IllegalArgumentException("a conta deve ter ao menos um papel");
        }
        if (roles.contains(AccountRole.ADMIN) && !roles.contains(AccountRole.USER)) {
            throw new IllegalArgumentException("o administrador também deve ter o papel USER");
        }
        return Set.copyOf(roles);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    public UUID getId() { return id; }
    public String getFullName() { return fullName; }
    public EmailAddress getEmail() { return email; }
    public PhoneNumber getPhone() { return phone; }
    public Gender getGender() { return gender; }
    public Username getUsername() { return username; }
    public AccountStatus getStatus() { return status; }
    public Set<AccountRole> getRoles() { return roles; }
    public String getPasswordHash() { return passwordHash; }
    public Instant getDecidedAt() { return decidedAt; }
    public UUID getDecidedBy() { return decidedBy; }
    public String getRejectionReason() { return rejectionReason; }
}
