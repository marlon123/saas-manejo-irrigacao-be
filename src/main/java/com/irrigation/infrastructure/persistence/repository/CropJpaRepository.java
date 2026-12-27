package com.irrigation.infrastructure.persistence.repository;

import com.irrigation.infrastructure.persistence.entity.CropEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Optional;
import java.util.UUID;

public interface CropJpaRepository extends JpaRepository<CropEntity, UUID> {
    Optional<CropEntity> findByIdAndOwnerId(UUID id, UUID ownerId);

    boolean existsByIdAndOwnerId(UUID id, UUID ownerId);

    Page<CropEntity> findByOwnerId(UUID ownerId, Pageable pageable);

    long countByOwnerId(UUID ownerId);
}
