package com.irrigation.infrastructure.persistence.mapper;

import com.irrigation.domain.model.Account;
import com.irrigation.domain.model.valueobjects.EmailAddress;
import com.irrigation.domain.model.valueobjects.PhoneNumber;
import com.irrigation.domain.model.valueobjects.Username;
import com.irrigation.infrastructure.persistence.entity.AccountEntity;
import org.springframework.stereotype.Component;

import java.time.ZoneOffset;
import java.util.EnumSet;

/**
 * Converte entre {@link AccountEntity} (persistência) e {@link Account} (domínio).
 * A data da decisão é gravada em UTC, como as demais colunas de auditoria.
 */
@Component
public class AccountPersistenceMapper {

    public Account toDomain(AccountEntity entity) {
        return new Account(
                entity.getId(),
                entity.getFullName(),
                new EmailAddress(entity.getEmail()),
                entity.getPhone() != null ? new PhoneNumber(entity.getPhone()) : null,
                entity.getGender(),
                new Username(entity.getUsername()),
                entity.getPasswordHash(),
                entity.getStatus(),
                entity.getRoles(),
                entity.getDecidedAt() != null ? entity.getDecidedAt().toInstant(ZoneOffset.UTC) : null,
                entity.getDecidedBy(),
                entity.getRejectionReason(),
                entity.getCreatedAt() != null ? entity.getCreatedAt().toInstant(ZoneOffset.UTC) : null);
    }

    public AccountEntity toEntity(Account account) {
        AccountEntity entity = AccountEntity.newInstance();
        entity.setId(account.getId());
        entity.setFullName(account.getFullName());
        entity.setEmail(account.getEmail().value());
        entity.setPhone(account.getPhone() != null ? account.getPhone().digits() : null);
        entity.setGender(account.getGender());
        entity.setUsername(account.getUsername().value());
        entity.setPasswordHash(account.getPasswordHash());
        entity.setStatus(account.getStatus());
        entity.setRoles(EnumSet.copyOf(account.getRoles()));
        entity.setDecidedAt(account.getDecidedAt() != null
                ? java.time.LocalDateTime.ofInstant(account.getDecidedAt(), ZoneOffset.UTC) : null);
        entity.setDecidedBy(account.getDecidedBy());
        entity.setRejectionReason(account.getRejectionReason());
        return entity;
    }
}
