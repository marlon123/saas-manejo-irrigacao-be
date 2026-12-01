package com.irrigation.infrastructure.persistence.mapper;

import com.irrigation.domain.model.ManualIrrigation;
import com.irrigation.domain.model.valueobjects.ManualIrrigationDepth;
import com.irrigation.infrastructure.persistence.entity.ManualIrrigationEntity;
import org.springframework.stereotype.Component;

/**
 * Converte entre {@link ManualIrrigationEntity} (persistência) e {@link ManualIrrigation} (domínio).
 */
@Component
public class ManualIrrigationPersistenceMapper {

    public ManualIrrigation toDomain(ManualIrrigationEntity entity) {
        return new ManualIrrigation(
                entity.getId(),
                entity.getAreaId(),
                entity.getManualIrrigationDate(),
                new ManualIrrigationDepth(entity.getManualIrrigationMm()));
    }

    public ManualIrrigationEntity toEntity(ManualIrrigation irrigation) {
        ManualIrrigationEntity entity = ManualIrrigationEntity.newInstance();
        entity.setId(irrigation.getId());
        entity.setAreaId(irrigation.getAreaId());
        entity.setManualIrrigationDate(irrigation.getDate());
        entity.setManualIrrigationMm(irrigation.getDepth().value());
        return entity;
    }
}
