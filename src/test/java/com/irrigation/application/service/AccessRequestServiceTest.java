package com.irrigation.application.service;

import com.irrigation.application.auth.CurrentUser;
import com.irrigation.application.auth.PasswordHasher;
import com.irrigation.application.pagination.PagedResult;
import com.irrigation.application.service.AccessRequestService.AccessRequestView;
import com.irrigation.application.service.AccessRequestService.RequestCommand;
import com.irrigation.application.service.PendingAccountRegistrar.Outcome;
import com.irrigation.application.validation.FieldViolation;
import com.irrigation.application.validation.ValidationFailedException;
import com.irrigation.domain.exception.BusinessRuleException;
import com.irrigation.domain.exception.EntityNotFoundException;
import com.irrigation.domain.model.Account;
import com.irrigation.domain.model.enums.AccountStatus;
import com.irrigation.domain.model.enums.Gender;
import com.irrigation.domain.model.valueobjects.EmailAddress;
import com.irrigation.domain.model.valueobjects.PhoneNumber;
import com.irrigation.domain.model.valueobjects.Username;
import com.irrigation.domain.repository.AccountRepository;
import com.irrigation.domain.repository.PageRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Solicitação, listagem, aprovação e rejeição de acesso (Req 2). */
class AccessRequestServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");
    private static final UUID ADMIN_ID = UUID.randomUUID();

    private final AccountRepository accounts = mock(AccountRepository.class);
    private final PendingAccountRegistrar registrar = mock(PendingAccountRegistrar.class);
    private final PasswordHasher hasher = raw -> "{bcrypt}hash";
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private AccessRequestService service;

    @BeforeEach
    void setUp() {
        when(currentUser.ownerId()).thenReturn(ADMIN_ID);
        service = new AccessRequestService(accounts, registrar, hasher, currentUser, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static RequestCommand valid() {
        return new RequestCommand("Luiz Paulo da Silva Campos", " Luiz@Example.com ", "Masculino",
                "(11) 91234-5678", "senha-segura-1");
    }

    private static Account pending() {
        return Account.request(UUID.randomUUID(), "Luiz Campos", EmailAddress.of("luiz@example.com"),
                PhoneNumber.of("11912345678"), Gender.MALE, Username.of("luiz.campos"), "{bcrypt}hash");
    }

    private List<FieldViolation> violationsOf(RequestCommand command) {
        try {
            service.request(command);
        } catch (ValidationFailedException e) {
            return e.getViolations();
        }
        throw new AssertionError("deveria ter falhado a validação");
    }

    @Test
    void validRequestIsRegisteredWithNormalizedDataAndTheHash() {
        when(registrar.register(anyString(), anyString(), any(), anyString(), anyString())).thenReturn(Outcome.CREATED);

        service.request(valid());

        verify(registrar).register("Luiz Paulo da Silva Campos", "luiz@example.com", Gender.MALE, "11912345678",
                "{bcrypt}hash");
    }

    @Test
    void existingEmailIsNotRevealedToTheCaller() {
        when(registrar.register(anyString(), anyString(), any(), anyString(), anyString()))
                .thenReturn(Outcome.EMAIL_ALREADY_REGISTERED);

        service.request(valid());
    }

    @Test
    void everyInvalidFieldIsReportedAtOnceAndNothingIsSaved() {
        List<FieldViolation> violations = violationsOf(new RequestCommand("Luiz", "sem-arroba", "Outro", "123", "curta"));

        assertThat(violations).extracting(FieldViolation::field)
                .containsExactlyInAnyOrder("fullName", "email", "gender", "phone", "password");
        verify(registrar, never()).register(anyString(), anyString(), any(), anyString(), anyString());
    }

    @Test
    void missingFieldsAreRequired() {
        List<FieldViolation> violations = violationsOf(new RequestCommand(null, null, null, null, null));

        assertThat(violations).extracting(FieldViolation::field)
                .containsExactlyInAnyOrder("fullName", "email", "gender", "phone", "password");
    }

    @Test
    void genderAcceptsOnlyTheExactLabels() {
        for (String gender : new String[] {"masculino", "MALE", "M", "", "Outro"}) {
            assertThat(violationsOf(new RequestCommand("Luiz Campos", "l@example.com", gender, "11912345678",
                    "senha-segura-1"))).extracting(FieldViolation::field).containsExactly("gender");
        }
    }

    @Test
    void nameWithoutARealSurnameIsRejectedInsteadOfFailingLater() {
        assertThat(violationsOf(new RequestCommand("Maria de", "l@example.com", "Feminino", "11912345678",
                "senha-segura-1"))).extracting(FieldViolation::field).containsExactly("fullName");
    }

    @Test
    void passwordMessageDoesNotEchoThePassword() {
        List<FieldViolation> violations = violationsOf(new RequestCommand("Luiz Campos", "l@example.com", "Masculino",
                "11912345678", "curta12"));

        assertThat(violations).singleElement().satisfies(v -> assertThat(v.message()).doesNotContain("curta12"));
        assertThat(new RequestCommand("Luiz Campos", "l@example.com", "Masculino", "11912345678", "curta12").toString())
                .doesNotContain("curta12");
    }

    @Test
    void listFiltersByStatusAndPages() {
        Account account = pending();
        when(accounts.findAllByStatus(eq(AccountStatus.PENDING), any(PageRequest.class))).thenReturn(List.of(account));
        when(accounts.countByStatus(AccountStatus.PENDING)).thenReturn(41L);

        PagedResult<AccessRequestView> result = service.list("pending", 1, 20);

        assertThat(result.totalElements()).isEqualTo(41);
        assertThat(result.totalPages()).isEqualTo(3);
        assertThat(result.page()).isEqualTo(1);
        assertThat(result.content()).singleElement().satisfies(view -> {
            assertThat(view.username()).isEqualTo("luiz.campos");
            assertThat(view.status()).isEqualTo(AccountStatus.PENDING);
            assertThat(view.phone()).isEqualTo("11912345678");
        });
    }

    @Test
    void listWithoutStatusReturnsEverything() {
        when(accounts.findAllByStatus(eq(null), any(PageRequest.class))).thenReturn(List.of());
        when(accounts.countByStatus(null)).thenReturn(0L);

        assertThat(service.list(null, null, null).content()).isEmpty();
    }

    @Test
    void invalidStatusOrPagingIsAValidationError() {
        assertThatThrownBy(() -> service.list("OUTRO", null, null)).isInstanceOf(ValidationFailedException.class);
        assertThatThrownBy(() -> service.list(null, -1, null)).isInstanceOf(ValidationFailedException.class);
        assertThatThrownBy(() -> service.list(null, null, 101)).isInstanceOf(ValidationFailedException.class);
    }

    @Test
    void approveRecordsTheAdminAndTheTime() {
        Account account = pending();
        when(accounts.findById(account.getId())).thenReturn(Optional.of(account));
        when(accounts.save(account)).thenReturn(account);

        AccessRequestView view = service.approve(account.getId());

        assertThat(view.status()).isEqualTo(AccountStatus.APPROVED);
        assertThat(view.decidedAt()).isEqualTo(NOW);
        assertThat(account.getDecidedBy()).isEqualTo(ADMIN_ID);
    }

    @Test
    void rejectDiscardsTheHashAndKeepsTheReason() {
        Account account = pending();
        when(accounts.findById(account.getId())).thenReturn(Optional.of(account));
        when(accounts.save(account)).thenReturn(account);

        AccessRequestView view = service.reject(account.getId(), "dados incompletos");

        assertThat(view.status()).isEqualTo(AccountStatus.REJECTED);
        assertThat(view.rejectionReason()).isEqualTo("dados incompletos");
        assertThat(account.getPasswordHash()).isNull();
    }

    @Test
    void decidingTwiceOrOnAMissingRequestFails() {
        Account account = pending();
        when(accounts.findById(account.getId())).thenReturn(Optional.of(account));
        when(accounts.save(account)).thenReturn(account);
        service.approve(account.getId());
        UUID missing = UUID.randomUUID();
        when(accounts.findById(missing)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.approve(account.getId())).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.reject(account.getId(), null)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.approve(missing)).isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void tooLongReasonIsAValidationErrorBeforeAnyChange() {
        Account account = pending();
        when(accounts.findById(account.getId())).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> service.reject(account.getId(), "x".repeat(501)))
                .isInstanceOf(ValidationFailedException.class);
        assertThat(account.getStatus()).isEqualTo(AccountStatus.PENDING);
    }
}
