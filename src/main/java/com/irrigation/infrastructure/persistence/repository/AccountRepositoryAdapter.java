package com.irrigation.infrastructure.persistence.repository;

import com.irrigation.domain.exception.DuplicateEmailException;
import com.irrigation.domain.exception.DuplicateUsernameException;
import com.irrigation.domain.model.Account;
import com.irrigation.domain.model.enums.AccountStatus;
import com.irrigation.domain.repository.AccountRepository;
import com.irrigation.domain.repository.PageRequest;
import com.irrigation.infrastructure.persistence.entity.AccountEntity;
import com.irrigation.infrastructure.persistence.mapper.AccountPersistenceMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Adaptador que implementa a porta de domínio {@link AccountRepository} com Spring Data JPA.
 * Traduz as violações dos índices únicos de nome de usuário e de email em exceções de domínio.
 */
@Repository
@Transactional
public class AccountRepositoryAdapter implements AccountRepository {

    static final String USERNAME_CONSTRAINT = "uk_accounts_username";
    static final String EMAIL_INDEX = "uq_accounts_active_email";

    /** Situações que ocupam o email (Req 2.9). */
    private static final List<AccountStatus> HOLDING_EMAIL = List.of(AccountStatus.PENDING, AccountStatus.APPROVED);

    private final AccountJpaRepository jpa;
    private final AccountPersistenceMapper mapper;

    public AccountRepositoryAdapter(AccountJpaRepository jpa, AccountPersistenceMapper mapper) {
        this.jpa = jpa;
        this.mapper = mapper;
    }

    @Override
    public Account save(Account account) {
        try {
            return mapper.toDomain(jpa.saveAndFlush(mapper.toEntity(account)));
        } catch (DataIntegrityViolationException e) {
            String details = causeMessages(e);
            if (details.contains(USERNAME_CONSTRAINT)) {
                throw new DuplicateUsernameException("Nome de usuário já em uso", e);
            }
            if (details.contains(EMAIL_INDEX)) {
                throw new DuplicateEmailException("Email já cadastrado", e);
            }
            throw e;
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Account> findById(UUID id) {
        return jpa.findById(id).map(mapper::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Account> findByUsername(String username) {
        return jpa.findByUsername(username).map(mapper::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Account> findHoldingEmail(String email) {
        return jpa.findByEmailAndStatusIn(email, HOLDING_EMAIL).map(mapper::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsByUsername(String username) {
        return jpa.existsByUsername(username);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsHoldingEmail(String email) {
        return jpa.existsByEmailAndStatusIn(email, HOLDING_EMAIL);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Account> findAllByStatus(AccountStatus status, PageRequest pageRequest) {
        Pageable pageable = org.springframework.data.domain.PageRequest.of(pageRequest.page(), pageRequest.size(),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
        Page<AccountEntity> page = status == null ? jpa.findAll(pageable) : jpa.findByStatus(status, pageable);
        return page.getContent().stream().map(mapper::toDomain).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long countByStatus(AccountStatus status) {
        return status == null ? jpa.count() : jpa.countByStatus(status);
    }

    private static String causeMessages(Throwable error) {
        StringBuilder messages = new StringBuilder();
        for (Throwable cause = error; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause.getMessage() != null) {
                messages.append(cause.getMessage()).append('\n');
            }
        }
        return messages.toString();
    }
}
