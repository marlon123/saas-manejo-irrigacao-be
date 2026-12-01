package com.irrigation.infrastructure.persistence.repository;

import com.irrigation.infrastructure.persistence.entity.ManualIrrigationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ManualIrrigationJpaRepository extends JpaRepository<ManualIrrigationEntity, UUID> {

    Optional<ManualIrrigationEntity> findByAreaIdAndManualIrrigationDate(UUID areaId, LocalDate manualIrrigationDate);

    /** Registros da área no período (inclusivo), em ordem crescente de data. */
    List<ManualIrrigationEntity> findByAreaIdAndManualIrrigationDateBetweenOrderByManualIrrigationDateAsc(
            UUID areaId, LocalDate from, LocalDate to);

    /**
     * Insere ou substitui, de forma atômica, a linha da área na data. Em conflito mantém o
     * {@code id} existente e atualiza o valor. {@code updated_at} fica a cargo do trigger.
     * O contexto de persistência é limpo para que a leitura seguinte veja a linha gravada.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            INSERT INTO manual_irrigation (id, area_id, manual_irrigation_date, manual_irrigation_mm)
            VALUES (:id, :areaId, :manualIrrigationDate, :manualIrrigationMm)
            ON CONFLICT (area_id, manual_irrigation_date) DO UPDATE
               SET manual_irrigation_mm = EXCLUDED.manual_irrigation_mm
            """, nativeQuery = true)
    int upsert(@Param("id") UUID id,
               @Param("areaId") UUID areaId,
               @Param("manualIrrigationDate") LocalDate manualIrrigationDate,
               @Param("manualIrrigationMm") BigDecimal manualIrrigationMm);
}
