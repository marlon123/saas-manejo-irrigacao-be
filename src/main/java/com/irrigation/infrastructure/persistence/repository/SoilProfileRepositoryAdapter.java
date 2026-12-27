package com.irrigation.infrastructure.persistence.repository;

import com.irrigation.domain.model.SoilProfile;
import com.irrigation.domain.repository.PageRequest;
import com.irrigation.domain.repository.SoilProfileRepository;
import com.irrigation.infrastructure.persistence.entity.SoilProfileEntity;
import com.irrigation.infrastructure.persistence.mapper.SoilProfilePersistenceMapper;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Adaptador que implementa a porta de domínio {@link SoilProfileRepository} com Spring Data JPA.
 */
@Repository
@Transactional
public class SoilProfileRepositoryAdapter implements SoilProfileRepository {

    private final SoilProfileJpaRepository jpa;
    private final SoilProfilePersistenceMapper mapper;

    public SoilProfileRepositoryAdapter(SoilProfileJpaRepository jpa, SoilProfilePersistenceMapper mapper) {
        this.jpa = jpa;
        this.mapper = mapper;
    }

    @Override
    public SoilProfile save(SoilProfile soilProfile, UUID ownerId) {
        SoilProfileEntity entity = mapper.toEntity(soilProfile);
        entity.setOwnerId(ownerId);
        return mapper.toDomain(jpa.save(entity));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SoilProfile> findByIdAndOwner(UUID id, UUID ownerId) {
        return jpa.findByIdAndOwnerId(id, ownerId).map(mapper::toDomain);
    }

    @Override
    public void deleteByIdAndOwner(UUID id, UUID ownerId) {
        try {
            jpa.findByIdAndOwnerId(id, ownerId).ifPresent(jpa::delete);
            jpa.flush();
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            RuntimeException translated = ForeignKeyViolationTranslator.translate(e, "o perfil de solo", id);
            throw translated != null ? translated : e;
        }
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsByIdAndOwner(UUID id, UUID ownerId) {
        return jpa.existsByIdAndOwnerId(id, ownerId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SoilProfile> findAllByOwner(UUID ownerId, PageRequest pageRequest) {
        Sort sort = Sort.by(Sort.Direction.ASC, "soilType").and(Sort.by(Sort.Direction.ASC, "id"));
        return jpa.findByOwnerId(ownerId,
                        org.springframework.data.domain.PageRequest.of(pageRequest.page(), pageRequest.size(), sort))
                .getContent().stream().map(mapper::toDomain).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long countByOwner(UUID ownerId) {
        return jpa.countByOwnerId(ownerId);
    }
}
