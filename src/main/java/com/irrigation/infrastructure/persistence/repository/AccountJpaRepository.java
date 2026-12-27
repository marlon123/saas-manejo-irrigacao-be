package com.irrigation.infrastructure.persistence.repository;

import com.irrigation.domain.model.enums.AccountStatus;
import com.irrigation.infrastructure.persistence.entity.AccountEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface AccountJpaRepository extends JpaRepository<AccountEntity, UUID> {

    Optional<AccountEntity> findByUsername(String username);

    boolean existsByUsername(String username);

    Optional<AccountEntity> findByEmailAndStatusIn(String email, Collection<AccountStatus> statuses);

    boolean existsByEmailAndStatusIn(String email, Collection<AccountStatus> statuses);

    Page<AccountEntity> findByStatus(AccountStatus status, Pageable pageable);

    long countByStatus(AccountStatus status);
}
