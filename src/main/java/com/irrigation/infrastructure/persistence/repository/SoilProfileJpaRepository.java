package com.irrigation.infrastructure.persistence.repository;

import com.irrigation.infrastructure.persistence.entity.SoilProfileEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Optional;
import java.util.UUID;

public interface SoilProfileJpaRepository extends JpaRepository<SoilProfileEntity, UUID> {
    Optional<SoilProfileEntity> findByIdAndOwnerId(UUID id, UUID ownerId);

    boolean existsByIdAndOwnerId(UUID id, UUID ownerId);

    Page<SoilProfileEntity> findByOwnerId(UUID ownerId, Pageable pageable);

    long countByOwnerId(UUID ownerId);
}
