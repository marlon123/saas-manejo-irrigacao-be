package com.irrigation.support;

import com.irrigation.domain.model.Recommendation;
import com.irrigation.domain.repository.PageRequest;
import com.irrigation.domain.repository.RecommendationRepository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Repositório em memória com a mesma semântica de filtro do adaptador JPA
 * (intervalo de datas inclusivo, mais recentes primeiro).
 */
public class InMemoryRecommendationRepository implements RecommendationRepository {

    private final List<Recommendation> store = new ArrayList<>();
    private InMemoryAreaRepository areas;

    /** Liga as áreas, que dizem de quem é cada uma (a recomendação herda o proprietário pela área). */
    void attachAreas(InMemoryAreaRepository areas) {
        this.areas = areas;
    }

    @Override
    public Recommendation save(Recommendation recommendation) {
        store.add(recommendation);
        return recommendation;
    }

    @Override
    public Optional<Recommendation> findByIdAndOwner(UUID id, UUID ownerId) {
        return store.stream().filter(r -> r.getId().equals(id)).filter(ownedBy(ownerId)).findFirst();
    }

    @Override
    public List<Recommendation> findByArea(UUID ownerId, UUID areaId, PageRequest pageRequest) {
        return page(ownedBy(ownerId).and(r -> r.getAreaId().equals(areaId)), pageRequest);
    }

    @Override
    public long countByArea(UUID ownerId, UUID areaId) {
        return count(ownedBy(ownerId).and(r -> r.getAreaId().equals(areaId)));
    }

    @Override
    public List<Recommendation> findByDateRange(UUID ownerId, LocalDateTime from, LocalDateTime to,
                                                PageRequest pageRequest) {
        return page(ownedBy(ownerId).and(inRange(from, to)), pageRequest);
    }

    @Override
    public long countByDateRange(UUID ownerId, LocalDateTime from, LocalDateTime to) {
        return count(ownedBy(ownerId).and(inRange(from, to)));
    }

    @Override
    public List<Recommendation> findByAreaAndDateRange(
            UUID ownerId, UUID areaId, LocalDateTime from, LocalDateTime to, PageRequest pageRequest) {
        return page(ownedBy(ownerId).and(r -> r.getAreaId().equals(areaId)).and(inRange(from, to)), pageRequest);
    }

    @Override
    public long countByAreaAndDateRange(UUID ownerId, UUID areaId, LocalDateTime from, LocalDateTime to) {
        return count(ownedBy(ownerId).and(r -> r.getAreaId().equals(areaId)).and(inRange(from, to)));
    }

    private Predicate<Recommendation> ownedBy(UUID ownerId) {
        return r -> areas != null && ownerId.equals(areas.ownerOf(r.getAreaId()));
    }

    /** Total de recomendações gravadas, de qualquer proprietário (só para asserções de teste). */
    public long count() {
        return store.size();
    }

    public Set<UUID> referencedAreaIds() {
        return store.stream().map(Recommendation::getAreaId).collect(Collectors.toSet());
    }

    private Predicate<Recommendation> inRange(LocalDateTime from, LocalDateTime to) {
        return r -> !r.getDateTime().isBefore(from) && !r.getDateTime().isAfter(to);
    }

    private List<Recommendation> page(Predicate<Recommendation> filter, PageRequest pageRequest) {
        return store.stream()
                .filter(filter)
                .sorted(Comparator.comparing(Recommendation::getDateTime).reversed())
                .skip(pageRequest.offset())
                .limit(pageRequest.size())
                .toList();
    }

    private long count(Predicate<Recommendation> filter) {
        return store.stream().filter(filter).count();
    }
}
