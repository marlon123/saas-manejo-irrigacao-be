package com.irrigation.infrastructure.persistence.repository;

import com.irrigation.domain.model.ManualIrrigation;
import com.irrigation.domain.repository.ManualIrrigationRepository;
import com.irrigation.infrastructure.persistence.mapper.ManualIrrigationPersistenceMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Adaptador que implementa a porta de domínio {@link ManualIrrigationRepository} com Spring Data JPA.
 */
@Repository
@Transactional
public class ManualIrrigationRepositoryAdapter implements ManualIrrigationRepository {

    private final ManualIrrigationJpaRepository jpa;
    private final ManualIrrigationPersistenceMapper mapper;

    public ManualIrrigationRepositoryAdapter(ManualIrrigationJpaRepository jpa,
                                              ManualIrrigationPersistenceMapper mapper) {
        this.jpa = jpa;
        this.mapper = mapper;
    }

    @Override
    public ManualIrrigation upsert(ManualIrrigation irrigation) {
        // INSERT ... ON CONFLICT atômico; a leitura seguinte, na mesma transação, devolve a linha persistida
        // (com o id existente, quando houve conflito).
        jpa.upsert(irrigation.getId(), irrigation.getAreaId(), irrigation.getDate(), irrigation.getDepth().value());
        return jpa.findByAreaIdAndManualIrrigationDate(irrigation.getAreaId(), irrigation.getDate())
                .map(mapper::toDomain)
                .orElseThrow(() -> new IllegalStateException(
                        "Irrigação aplicada não encontrada após o upsert: área "
                                + irrigation.getAreaId() + ", data " + irrigation.getDate()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ManualIrrigation> findByAreaAndDate(UUID areaId, LocalDate date) {
        return jpa.findByAreaIdAndManualIrrigationDate(areaId, date).map(mapper::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ManualIrrigation> findByAreaAndPeriod(UUID areaId, LocalDate from, LocalDate to) {
        return jpa.findByAreaIdAndManualIrrigationDateBetweenOrderByManualIrrigationDateAsc(areaId, from, to)
                .stream().map(mapper::toDomain).toList();
    }
}