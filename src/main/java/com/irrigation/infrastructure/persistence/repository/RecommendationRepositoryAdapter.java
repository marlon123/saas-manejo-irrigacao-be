package com.irrigation.infrastructure.persistence.repository;

import com.irrigation.domain.model.Recommendation;
import com.irrigation.domain.repository.PageRequest;
import com.irrigation.domain.repository.RecommendationRepository;
import com.irrigation.infrastructure.persistence.mapper.RecommendationPersistenceMapper;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Adaptador que implementa a porta de domínio {@link RecommendationRepository}
 * com Spring Data JPA. Resultados ordenados do mais recente para o mais antigo.
 */
@Repository
@Transactional
public class RecommendationRepositoryAdapter implements RecommendationRepository {

    private static final Sort DEFAULT_SORT =
            Sort.by(Sort.Direction.DESC, "dateTime").and(Sort.by(Sort.Direction.ASC, "id"));

    private final RecommendationJpaRepository jpa;
    private final RecommendationPersistenceMapper mapper;

    public RecommendationRepositoryAdapter(RecommendationJpaRepository jpa, RecommendationPersistenceMapper mapper) {
        this.jpa = jpa;
        this.mapper = mapper;
    }

    @Override
    public Recommendation save(Recommendation recommendation) {
        return mapper.toDomain(jpa.save(mapper.toEntity(recommendation)));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Recommendation> findByIdAndOwner(UUID id, UUID ownerId) {
        return jpa.findByIdAndOwner(id, ownerId).map(mapper::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Recommendation> findByArea(UUID ownerId, UUID areaId, PageRequest pageRequest) {
        return jpa.findByOwnerAndArea(ownerId, areaId, pageable(pageRequest)).stream().map(mapper::toDomain).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long countByArea(UUID ownerId, UUID areaId) {
        return jpa.countByOwnerAndArea(ownerId, areaId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Recommendation> findByDateRange(
            UUID ownerId, LocalDateTime from, LocalDateTime to, PageRequest pageRequest) {
        return jpa.findByOwnerAndDateRange(ownerId, from, to, pageable(pageRequest))
                .stream().map(mapper::toDomain).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long countByDateRange(UUID ownerId, LocalDateTime from, LocalDateTime to) {
        return jpa.countByOwnerAndDateRange(ownerId, from, to);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Recommendation> findByAreaAndDateRange(
            UUID ownerId, UUID areaId, LocalDateTime from, LocalDateTime to, PageRequest pageRequest) {
        return jpa.findByOwnerAndAreaAndDateRange(ownerId, areaId, from, to, pageable(pageRequest))
                .stream().map(mapper::toDomain).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long countByAreaAndDateRange(UUID ownerId, UUID areaId, LocalDateTime from, LocalDateTime to) {
        return jpa.countByOwnerAndAreaAndDateRange(ownerId, areaId, from, to);
    }

    private Pageable pageable(PageRequest pageRequest) {
        return org.springframework.data.domain.PageRequest.of(pageRequest.page(), pageRequest.size(), DEFAULT_SORT);
    }
}
