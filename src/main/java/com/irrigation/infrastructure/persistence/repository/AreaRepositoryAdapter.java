package com.irrigation.infrastructure.persistence.repository;

import com.irrigation.domain.model.Area;
import com.irrigation.domain.repository.AreaRepository;
import com.irrigation.domain.repository.PageRequest;
import com.irrigation.infrastructure.persistence.entity.AreaEntity;
import com.irrigation.infrastructure.persistence.mapper.AreaPersistenceMapper;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Adaptador que implementa a porta de domínio {@link AreaRepository} com Spring Data JPA.
 */
@Repository
@Transactional
public class AreaRepositoryAdapter implements AreaRepository {

    /** Campos de ordenação aceitos (Req 1.5) mapeados para propriedades da entidade. */
    private static final Map<String, String> SORTABLE_FIELDS = Map.of(
            "name", "name",
            "areaHectares", "areaHectares");

    private final AreaJpaRepository jpa;
    private final AreaPersistenceMapper mapper;

    public AreaRepositoryAdapter(AreaJpaRepository jpa, AreaPersistenceMapper mapper) {
        this.jpa = jpa;
        this.mapper = mapper;
    }

    @Override
    public Area save(Area area, UUID ownerId) {
        AreaEntity entity = mapper.toEntity(area);
        entity.setOwnerId(ownerId);
        return mapper.toDomain(jpa.save(entity));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Area> findByIdAndOwner(UUID id, UUID ownerId) {
        return jpa.findByIdAndOwnerId(id, ownerId).map(mapper::toDomain);
    }

    @Override
    public void deleteByIdAndOwner(UUID id, UUID ownerId) {
        try {
            jpa.findByIdAndOwnerId(id, ownerId).ifPresent(jpa::delete);
            jpa.flush();
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            throw translateOrRethrow(e, id);
        }
    }

    private static RuntimeException translateOrRethrow(RuntimeException e, UUID id) {
        RuntimeException translated = ForeignKeyViolationTranslator.translate(e, "a área", id);
        return translated != null ? translated : e;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsByIdAndOwner(UUID id, UUID ownerId) {
        return jpa.existsByIdAndOwnerId(id, ownerId);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isReferencedByRecommendations(UUID areaId) {
        return jpa.isReferencedByRecommendations(areaId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Area> findAllByOwner(UUID ownerId, PageRequest pageRequest, String sortBy, String sortDirection) {
        String property = sortBy == null ? "name" : SORTABLE_FIELDS.get(sortBy);
        if (property == null) {
            throw new IllegalArgumentException(
                    "campo de ordenação inválido: " + sortBy + ". Valores aceitos: " + SORTABLE_FIELDS.keySet());
        }
        Sort.Direction direction = "desc".equalsIgnoreCase(sortDirection) ? Sort.Direction.DESC : Sort.Direction.ASC;
        if ("areaHectares".equals(property)) {
            // areaHectares pode ser nulo (Req 3.1): os nulos ficam sempre no fim, nas duas direções.
            // O Spring Data ignora nullsLast no findAll(Pageable), então a ordenação está nas consultas do repositório.
            org.springframework.data.domain.Pageable unsorted =
                    org.springframework.data.domain.PageRequest.of(pageRequest.page(), pageRequest.size());
            var page = direction == Sort.Direction.DESC
                    ? jpa.findAllOrderByAreaHectaresDescNullsLast(ownerId, unsorted)
                    : jpa.findAllOrderByAreaHectaresAscNullsLast(ownerId, unsorted);
            return page.getContent().stream().map(mapper::toDomain).toList();
        }
        // "id" como desempate garante paginação estável
        Sort sort = Sort.by(new Sort.Order(direction, property))
                .and(Sort.by(Sort.Direction.ASC, "id"));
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
