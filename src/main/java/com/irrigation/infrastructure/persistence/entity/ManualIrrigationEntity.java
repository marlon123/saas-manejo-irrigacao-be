package com.irrigation.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Modelo de persistência da tabela {@code manual_irrigation}. Separado do agregado de domínio
 * {@link com.irrigation.domain.model.ManualIrrigation}. As colunas {@code created_at} e
 * {@code updated_at} são mantidas só pelo banco e não são mapeadas.
 */
@Entity
@Table(name = "manual_irrigation")
public class ManualIrrigationEntity {

    @Id
    private UUID id;

    @Column(name = "area_id", nullable = false)
    private UUID areaId;

    @Column(name = "manual_irrigation_date", nullable = false)
    private LocalDate manualIrrigationDate;

    @Column(name = "manual_irrigation_mm", nullable = false, precision = 8, scale = 3)
    private BigDecimal manualIrrigationMm;

    protected ManualIrrigationEntity() {
        // exigido pelo JPA
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getAreaId() { return areaId; }
    public void setAreaId(UUID areaId) { this.areaId = areaId; }
    public LocalDate getManualIrrigationDate() { return manualIrrigationDate; }
    public void setManualIrrigationDate(LocalDate manualIrrigationDate) { this.manualIrrigationDate = manualIrrigationDate; }
    public BigDecimal getManualIrrigationMm() { return manualIrrigationMm; }
    public void setManualIrrigationMm(BigDecimal manualIrrigationMm) { this.manualIrrigationMm = manualIrrigationMm; }

    public static ManualIrrigationEntity newInstance() {
        return new ManualIrrigationEntity();
    }
}
