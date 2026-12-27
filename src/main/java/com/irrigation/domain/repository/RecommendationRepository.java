package com.irrigation.domain.repository;

import com.irrigation.domain.model.Recommendation;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Porta de repositório para agregados {@link Recommendation}.
 * Implementada pela camada de infraestrutura com Spring Data JPA.
 *
 * <p>A recomendação herda o proprietário pela área (Req 3.4). Toda consulta recebe o proprietário e devolve só
 * recomendações de áreas dele (Req 3.3).
 */
public interface RecommendationRepository {

    /** Grava a recomendação. Quem chama já confirmou que a área é do usuário. */
    Recommendation save(Recommendation recommendation);

    Optional<Recommendation> findByIdAndOwner(UUID id, UUID ownerId);

    /**
     * Filtra recomendações por área. (Req 5.2)
     */
    List<Recommendation> findByArea(UUID ownerId, UUID areaId, PageRequest pageRequest);

    long countByArea(UUID ownerId, UUID areaId);

    /**
     * Filtra recomendações por intervalo de datas. (Req 5.3)
     */
    List<Recommendation> findByDateRange(UUID ownerId, LocalDateTime from, LocalDateTime to, PageRequest pageRequest);

    long countByDateRange(UUID ownerId, LocalDateTime from, LocalDateTime to);

    /**
     * Filtra recomendações por área e intervalo de datas. (Req 5.4)
     */
    List<Recommendation> findByAreaAndDateRange(
            UUID ownerId, UUID areaId, LocalDateTime from, LocalDateTime to, PageRequest pageRequest);

    long countByAreaAndDateRange(UUID ownerId, UUID areaId, LocalDateTime from, LocalDateTime to);
}
