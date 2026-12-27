package com.irrigation.infrastructure.persistence.repository;

import com.irrigation.infrastructure.persistence.entity.RecommendationEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Consultas de recomendações. A recomendação herda o proprietário pela área: toda consulta restringe às áreas
 * do proprietário (Req 3.3, 3.4).
 */
public interface RecommendationJpaRepository extends JpaRepository<RecommendationEntity, UUID> {

    String OWNED = "r.areaId in (select a.id from AreaEntity a where a.ownerId = :ownerId)";

    @Query("select r from RecommendationEntity r where r.id = :id and " + OWNED)
    Optional<RecommendationEntity> findByIdAndOwner(@Param("id") UUID id, @Param("ownerId") UUID ownerId);

    @Query("select r from RecommendationEntity r where r.areaId = :areaId and " + OWNED)
    List<RecommendationEntity> findByOwnerAndArea(
            @Param("ownerId") UUID ownerId, @Param("areaId") UUID areaId, Pageable pageable);

    @Query("select count(r) from RecommendationEntity r where r.areaId = :areaId and " + OWNED)
    long countByOwnerAndArea(@Param("ownerId") UUID ownerId, @Param("areaId") UUID areaId);

    @Query("select r from RecommendationEntity r where r.dateTime between :from and :to and " + OWNED)
    List<RecommendationEntity> findByOwnerAndDateRange(
            @Param("ownerId") UUID ownerId, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to,
            Pageable pageable);

    @Query("select count(r) from RecommendationEntity r where r.dateTime between :from and :to and " + OWNED)
    long countByOwnerAndDateRange(
            @Param("ownerId") UUID ownerId, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Query("select r from RecommendationEntity r where r.areaId = :areaId and r.dateTime between :from and :to and "
            + OWNED)
    List<RecommendationEntity> findByOwnerAndAreaAndDateRange(
            @Param("ownerId") UUID ownerId, @Param("areaId") UUID areaId, @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to, Pageable pageable);

    @Query("select count(r) from RecommendationEntity r where r.areaId = :areaId and r.dateTime between :from and :to "
            + "and " + OWNED)
    long countByOwnerAndAreaAndDateRange(
            @Param("ownerId") UUID ownerId, @Param("areaId") UUID areaId, @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to);
}
