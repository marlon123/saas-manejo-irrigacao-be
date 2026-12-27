package com.irrigation.application.service;

import com.irrigation.application.auth.CurrentUser;
import com.irrigation.application.auth.PasswordHasher;
import com.irrigation.application.pagination.PageParams;
import com.irrigation.application.pagination.PagedResult;
import com.irrigation.application.validation.ViolationCollector;
import com.irrigation.domain.exception.EntityNotFoundException;
import com.irrigation.domain.model.Account;
import com.irrigation.domain.model.enums.AccountStatus;
import com.irrigation.domain.model.enums.Gender;
import com.irrigation.domain.model.valueobjects.EmailAddress;
import com.irrigation.domain.model.valueobjects.PasswordPolicy;
import com.irrigation.domain.model.valueobjects.PhoneNumber;
import com.irrigation.domain.model.valueobjects.Username;
import com.irrigation.domain.repository.AccountRepository;
import com.irrigation.domain.repository.PageRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * Casos de uso de solicitação e aprovação de acesso (Req 2).
 *
 * <p>A solicitação pública não confirma se o email já existe: o resultado é o mesmo (Req 2.6). Nenhum log
 * traz email, telefone ou senha.
 */
@Service
public class AccessRequestService {

    private static final Logger log = LoggerFactory.getLogger(AccessRequestService.class);
    private static final String ENTITY = "Solicitação de acesso";

    /** Dados da solicitação, como chegam da API (o sexo é {@code Masculino} ou {@code Feminino}). */
    public record RequestCommand(String fullName, String email, String gender, String phone, String password) {

        /** Evita que a senha apareça se o objeto for impresso por engano. */
        @Override
        public String toString() {
            return "RequestCommand[password=***]";
        }
    }

    /** Solicitação para o administrador: nunca inclui hash nem senha. */
    public record AccessRequestView(
            UUID id,
            String fullName,
            String email,
            String phone,
            Gender gender,
            String username,
            AccountStatus status,
            Instant createdAt,
            Instant decidedAt,
            String rejectionReason) {
    }

    private final AccountRepository accounts;
    private final PendingAccountRegistrar registrar;
    private final PasswordHasher passwordHasher;
    private final CurrentUser currentUser;
    private final Clock clock;

    public AccessRequestService(AccountRepository accounts, PendingAccountRegistrar registrar,
                                PasswordHasher passwordHasher, CurrentUser currentUser, Clock clock) {
        this.accounts = accounts;
        this.registrar = registrar;
        this.passwordHasher = passwordHasher;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /**
     * Valida todos os campos (400 com {@code violations[]}) e grava a solicitação como {@code PENDING}.
     * Não é transacional de propósito (veja {@link PendingAccountRegistrar}).
     */
    public void request(RequestCommand command) {
        ViolationCollector violations = new ViolationCollector();
        String fullName = violations.build("fullName", command.fullName(), raw -> {
            String normalized = Account.normalizeFullName(raw);
            Username.baseFrom(normalized);
            return normalized;
        });
        EmailAddress email = violations.build("email", command.email(), EmailAddress::of);
        PhoneNumber phone = violations.build("phone", command.phone(), PhoneNumber::of);
        Gender gender = violations.build("gender", command.gender(), AccessRequestService::parseGender);
        if (violations.require("password", command.password()) != null) {
            violations.check("password", () -> PasswordPolicy.requireValid(command.password()));
        }
        violations.throwIfAny();

        // O hash é calculado nos dois casos (email novo ou já cadastrado), para o tempo não os distinguir.
        String hash = passwordHasher.hash(command.password());
        PendingAccountRegistrar.Outcome outcome =
                registrar.register(fullName, email.value(), gender, phone.digits(), hash);
        log.info("Solicitação de acesso recebida ({})", outcome == PendingAccountRegistrar.Outcome.CREATED
                ? "nova" : "email já cadastrado");
    }

    @Transactional(readOnly = true)
    public PagedResult<AccessRequestView> list(String status, Integer page, Integer size) {
        ViolationCollector violations = new ViolationCollector();
        AccountStatus filter = violations.buildOptional("status", status, AccessRequestService::parseStatus);
        violations.throwIfAny();
        PageRequest pageRequest = PageParams.resolve(page, size);
        var content = accounts.findAllByStatus(filter, pageRequest).stream().map(AccessRequestService::view).toList();
        return PagedResult.of(content, pageRequest.page(), pageRequest.size(), accounts.countByStatus(filter));
    }

    @Transactional
    public AccessRequestView approve(UUID id) {
        Account account = find(id);
        UUID adminId = currentUser.ownerId();
        account.approve(adminId, clock.instant());
        Account saved = accounts.save(account);
        log.info("Solicitação {} aprovada por {}", id, adminId);
        return view(saved);
    }

    @Transactional
    public AccessRequestView reject(UUID id, String reason) {
        ViolationCollector violations = new ViolationCollector();
        if (reason != null && reason.strip().length() > Account.REJECTION_REASON_MAX_LENGTH) {
            violations.add("reason", "deve ter no máximo " + Account.REJECTION_REASON_MAX_LENGTH + " caracteres");
        }
        violations.throwIfAny();
        Account account = find(id);
        UUID adminId = currentUser.ownerId();
        account.reject(adminId, reason, clock.instant());
        Account saved = accounts.save(account);
        log.info("Solicitação {} rejeitada por {}", id, adminId);
        return view(saved);
    }

    private Account find(UUID id) {
        return accounts.findById(id).orElseThrow(() -> new EntityNotFoundException(ENTITY, id));
    }

    private static AccessRequestView view(Account account) {
        return new AccessRequestView(account.getId(), account.getFullName(), account.getEmail().value(),
                account.getPhone() != null ? account.getPhone().digits() : null, account.getGender(),
                account.getUsername().value(), account.getStatus(), account.getCreatedAt(), account.getDecidedAt(),
                account.getRejectionReason());
    }

    private static Gender parseGender(String raw) {
        return switch (raw) {
            case "Masculino" -> Gender.MALE;
            case "Feminino" -> Gender.FEMALE;
            default -> throw new IllegalArgumentException("deve ser Masculino ou Feminino");
        };
    }

    private static AccountStatus parseStatus(String raw) {
        try {
            return AccountStatus.valueOf(raw.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("deve ser PENDING, APPROVED ou REJECTED");
        }
    }
}
