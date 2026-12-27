package com.irrigation.infrastructure.persistence.repository;

import com.irrigation.domain.model.Crop;
import com.irrigation.domain.repository.CropRepository;
import com.irrigation.domain.repository.PageRequest;
import com.irrigation.infrastructure.persistence.entity.CropEntity;
import com.irrigation.infrastructure.persistence.mapper.CropPersistenceMapper;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Adaptador que implementa a porta de domínio {@link CropRepository} com Spring Data JPA.
 */
@Repository
@Transactional
public class CropRepositoryAdapter implements CropRepository {

    private final CropJpaRepository jpa;
    private final CropPersistenceMapper mapper;

    public CropRepositoryAdapter(CropJpaRepository jpa, CropPersistenceMapper mapper) {
        this.jpa = jpa;
        this.mapper = mapper;
    }

    @Override
    public Crop save(Crop crop, UUID ownerId) {
        CropEntity entity = mapper.toEntity(crop);
        entity.setOwnerId(ownerId);
        return mapper.toDomain(jpa.save(entity));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Crop> findByIdAndOwner(UUID id, UUID ownerId) {
        return jpa.findByIdAndOwnerId(id, ownerId).map(mapper::toDomain);
    }

    @Override
    public void deleteByIdAndOwner(UUID id, UUID ownerId) {
        try {
            jpa.findByIdAndOwnerId(id, ownerId).ifPresent(jpa::delete);
            jpa.flush();
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            RuntimeException translated = ForeignKeyViolationTranslator.translate(e, "a cultura", id);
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
    public List<Crop> findAllByOwner(UUID ownerId, PageRequest pageRequest) {
        Sort sort = Sort.by(Sort.Direction.ASC, "name").and(Sort.by(Sort.Direction.ASC, "id"));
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
