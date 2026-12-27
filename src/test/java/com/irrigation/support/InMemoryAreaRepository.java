package com.irrigation.support;

import com.irrigation.domain.model.Area;
import com.irrigation.domain.repository.AreaRepository;
import com.irrigation.domain.repository.PageRequest;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Repositório de áreas em memória. A referência por recomendações é consultada
 * no {@link InMemoryRecommendationRepository} informado.
 */
public class InMemoryAreaRepository implements AreaRepository {

    private final Map<UUID, Area> store = new LinkedHashMap<>();
    private final Map<UUID, UUID> owners = new LinkedHashMap<>();
    private final InMemoryRecommendationRepository recommendations;

    public InMemoryAreaRepository(InMemoryRecommendationRepository recommendations) {
        this.recommendations = recommendations;
        recommendations.attachAreas(this);
    }

    @Override
    public Area save(Area area, UUID ownerId) {
        store.put(area.getId(), area);
        owners.putIfAbsent(area.getId(), ownerId);
        return area;
    }

    /** Proprietário da área, ou nulo se ela não existe (apoia o repositório de recomendações em memória). */
    UUID ownerOf(UUID areaId) {
        return owners.get(areaId);
    }

    @Override
    public Optional<Area> findByIdAndOwner(UUID id, UUID ownerId) {
        return owned(id, ownerId) ? Optional.of(store.get(id)) : Optional.empty();
    }

    @Override
    public void deleteByIdAndOwner(UUID id, UUID ownerId) {
        if (owned(id, ownerId)) {
            store.remove(id);
            owners.remove(id);
        }
    }

    @Override
    public boolean existsByIdAndOwner(UUID id, UUID ownerId) {
        return owned(id, ownerId);
    }

    @Override
    public boolean isReferencedByRecommendations(UUID areaId) {
        return recommendations.referencedAreaIds().contains(areaId);
    }

    @Override
    public List<Area> findAllByOwner(UUID ownerId, PageRequest pageRequest, String sortBy, String sortDirection) {
        Comparator<Area> comparator = "areaHectares".equals(sortBy)
                ? Comparator.comparing(a -> a.getAreaHectares().value())
                : Comparator.comparing(Area::getName);
        if ("desc".equalsIgnoreCase(sortDirection)) {
            comparator = comparator.reversed();
        }
        return store.values().stream()
                .filter(a -> ownerId.equals(owners.get(a.getId())))
                .sorted(comparator)
                .skip(pageRequest.offset())
                .limit(pageRequest.size())
                .toList();
    }

    @Override
    public long countByOwner(UUID ownerId) {
        return owners.values().stream().filter(ownerId::equals).count();
    }

    private boolean owned(UUID id, UUID ownerId) {
        return store.containsKey(id) && ownerId.equals(owners.get(id));
    }
}
