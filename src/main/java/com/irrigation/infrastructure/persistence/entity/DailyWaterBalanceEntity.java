package com.irrigation.infrastructure.persistence.entity;

import com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Modelo de persistência da tabela {@code daily_water_balance}. Separado do agregado de domínio
 * {@link com.irrigation.domain.model.DailyWaterBalance}.
 *
 * <p>O registro é imutável (triggers da migração V6). Por isso todas as colunas são
 * {@code updatable = false}, exceto {@code is_current}, que só muda por consulta em lote
 * ({@code DailyWaterBalanceJpaRepository#markNotCurrent}).
 *
 * <p>ETc, CAD, AFDi, AFDf e DH são {@code NUMERIC} sem escala no banco. O mapeamento omite
 * {@code precision} e {@code scale} de propósito: o Hibernate só os usa para gerar DDL (aqui o
 * esquema é do Flyway e a validação compara apenas o tipo), e o valor é lido e gravado como
 * {@link BigDecimal} sem perda de casas.
 *
 * <p>As datas e horas ficam em UTC. {@code calculated_at} é {@code TIMESTAMP} sem fuso.
 */
@Entity
@Table(name = "daily_water_balance")
public class DailyWaterBalanceEntity {

    @Id
    private UUID id;

    @Column(name = "area_id", nullable = false, updatable = false)
    private UUID areaId;

    @Column(name = "balance_date", nullable = false, updatable = false)
    private LocalDate balanceDate;

    @Column(name = "crop_id", nullable = false, updatable = false)
    private UUID cropId;

    @Column(name = "soil_profile_id", nullable = false, updatable = false)
    private UUID soilProfileId;

    @Column(name = "management_plan_id", nullable = false, updatable = false)
    private UUID managementPlanId;

    /** Dia do ciclo legado (antes da V7); anulável e substituído por {@code cycle_day}. */
    @Column(name = "cycle_day_tr", nullable = true, updatable = false)
    private Integer cycleDayTr;

    /** Contexto do ciclo derivado do plano (V7); nulo em balanços gravados antes da V7. */
    @Column(name = "cycle_day", nullable = true, updatable = false)
    private Integer cycleDay;

    @Column(name = "min_irrigation_interval_days", nullable = true, updatable = false)
    private Integer minIrrigationIntervalDays;

    @Column(name = "days_since_reference", nullable = true, updatable = false)
    private Integer daysSinceReference;
    @Column(name = "applied_depth", nullable = true, updatable = false)
    private BigDecimal appliedDepth;
    @Column(name = "first_day_of_first_plan", nullable = true, updatable = false)
    private Boolean firstDayOfFirstPlan;

    // Entradas (snapshot, mesma escala da coluna de origem)
    @Column(name = "etp_mm", nullable = false, updatable = false, precision = 8, scale = 3)
    private BigDecimal etpMm;

    @Column(name = "precipitation_mm", nullable = false, updatable = false, precision = 8, scale = 3)
    private BigDecimal precipitationMm;

    @Column(name = "manual_irrigation_mm", nullable = false, updatable = false, precision = 8, scale = 3)
    private BigDecimal manualIrrigationMm;

    @Column(name = "field_capacity_pct", nullable = false, updatable = false, precision = 5, scale = 2)
    private BigDecimal fieldCapacityPct;

    @Column(name = "wilting_point_pct", nullable = false, updatable = false, precision = 5, scale = 2)
    private BigDecimal wiltingPointPct;

    @Column(name = "bulk_density_g_cm3", nullable = false, updatable = false, precision = 6, scale = 3)
    private BigDecimal bulkDensityGCm3;

    @Column(name = "root_depth_mm", nullable = false, updatable = false, precision = 10, scale = 2)
    private BigDecimal rootDepthMm;

    @Column(name = "kc", nullable = false, updatable = false, precision = 4, scale = 2)
    private BigDecimal kc;

    @Column(name = "f_factor", nullable = false, updatable = false, precision = 5, scale = 4)
    private BigDecimal fFactor;

    @Column(name = "sprinkler_rate_mm_h", nullable = false, updatable = false, precision = 10, scale = 4)
    private BigDecimal sprinklerRateMmH;

    // Resultados: NUMERIC sem escala (sem precision/scale)
    @Column(name = "etc_mm", nullable = false, updatable = false)
    private BigDecimal etcMm;

    @Column(name = "cad_mm", nullable = false, updatable = false)
    private BigDecimal cadMm;

    @Column(name = "afd_initial_mm", nullable = false, updatable = false)
    private BigDecimal afdInitialMm;

    @Column(name = "afd_final_mm", nullable = false, updatable = false)
    private BigDecimal afdFinalMm;

    @Column(name = "water_deficit_mm", nullable = false, updatable = false)
    private BigDecimal waterDeficitMm;

    @Column(name = "irrigation_recommended", nullable = false, updatable = false)
    private boolean irrigationRecommended;

    @Column(name = "no_recommendation_reason", length = 50, updatable = false)
    private String noRecommendationReason;

    @Column(name = "operating_time_hours", nullable = false, updatable = false, precision = 24, scale = 10)
    private BigDecimal operatingTimeHours;

    /** Sistema de irrigação do plano no momento do cálculo (V11); nulo em balanços anteriores. */
    @Enumerated(EnumType.STRING)
    @Column(name = "irrigation_system", nullable = true, updatable = false, length = 20)
    private ManagementPlanIrrigationSystem irrigationSystem;

    // Tempo de volta do pivô central (V11); todas nulas quando não há resultado do pivô
    @Column(name = "pivot_timing_status", nullable = true, updatable = false, length = 30)
    private String pivotTimingStatus;

    @Column(name = "pivot_speed_percent", nullable = true, updatable = false)
    private Integer pivotSpeedPercent;

    @Column(name = "pivot_depth_mm", nullable = true, updatable = false, precision = 5, scale = 1)
    private BigDecimal pivotDepthMm;

    @Column(name = "pivot_lap_time_hours", nullable = true, updatable = false, precision = 6, scale = 2)
    private BigDecimal pivotLapTimeHours;

    // Controle
    @Column(name = "calculated_at", nullable = false, updatable = false)
    private LocalDateTime calculatedAt;

    @Column(name = "methodology_id", nullable = false, updatable = false, length = 100)
    private String methodologyId;

    @Column(name = "methodology_version", nullable = false, updatable = false, length = 50)
    private String methodologyVersion;

    @Column(name = "revision", nullable = false, updatable = false)
    private int revision;

    /** Única coluna alterável, e só por consulta em lote (true para false). */
    @Column(name = "is_current", nullable = false)
    private boolean current;

    protected DailyWaterBalanceEntity() {
        // exigido pelo JPA
    }

    public static DailyWaterBalanceEntity newInstance() {
        return new DailyWaterBalanceEntity();
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getAreaId() { return areaId; }
    public void setAreaId(UUID areaId) { this.areaId = areaId; }
    public LocalDate getBalanceDate() { return balanceDate; }
    public void setBalanceDate(LocalDate balanceDate) { this.balanceDate = balanceDate; }
    public UUID getCropId() { return cropId; }
    public void setCropId(UUID cropId) { this.cropId = cropId; }
    public UUID getSoilProfileId() { return soilProfileId; }
    public void setSoilProfileId(UUID soilProfileId) { this.soilProfileId = soilProfileId; }
    public UUID getManagementPlanId() { return managementPlanId; }
    public void setManagementPlanId(UUID managementPlanId) { this.managementPlanId = managementPlanId; }
    public Integer getCycleDayTr() { return cycleDayTr; }
    public void setCycleDayTr(Integer cycleDayTr) { this.cycleDayTr = cycleDayTr; }
    public Integer getCycleDay() { return cycleDay; }
    public void setCycleDay(Integer cycleDay) { this.cycleDay = cycleDay; }
    public Integer getMinIrrigationIntervalDays() { return minIrrigationIntervalDays; }
    public void setMinIrrigationIntervalDays(Integer minIrrigationIntervalDays) {
        this.minIrrigationIntervalDays = minIrrigationIntervalDays;
    }
    public Integer getDaysSinceReference() { return daysSinceReference; }
    public void setDaysSinceReference(Integer daysSinceReference) { this.daysSinceReference = daysSinceReference; }
    public BigDecimal getAppliedDepth() { return appliedDepth; }
    public void setAppliedDepth(BigDecimal appliedDepth) { this.appliedDepth = appliedDepth; }
    public Boolean getFirstDayOfFirstPlan() { return firstDayOfFirstPlan; }
    public void setFirstDayOfFirstPlan(Boolean firstDayOfFirstPlan) { this.firstDayOfFirstPlan = firstDayOfFirstPlan; }
    public BigDecimal getEtpMm() { return etpMm; }
    public void setEtpMm(BigDecimal etpMm) { this.etpMm = etpMm; }
    public BigDecimal getPrecipitationMm() { return precipitationMm; }
    public void setPrecipitationMm(BigDecimal precipitationMm) { this.precipitationMm = precipitationMm; }
    public BigDecimal getManualIrrigationMm() { return manualIrrigationMm; }
    public void setManualIrrigationMm(BigDecimal manualIrrigationMm) { this.manualIrrigationMm = manualIrrigationMm; }
    public BigDecimal getFieldCapacityPct() { return fieldCapacityPct; }
    public void setFieldCapacityPct(BigDecimal fieldCapacityPct) { this.fieldCapacityPct = fieldCapacityPct; }
    public BigDecimal getWiltingPointPct() { return wiltingPointPct; }
    public void setWiltingPointPct(BigDecimal wiltingPointPct) { this.wiltingPointPct = wiltingPointPct; }
    public BigDecimal getBulkDensityGCm3() { return bulkDensityGCm3; }
    public void setBulkDensityGCm3(BigDecimal bulkDensityGCm3) { this.bulkDensityGCm3 = bulkDensityGCm3; }
    public BigDecimal getRootDepthMm() { return rootDepthMm; }
    public void setRootDepthMm(BigDecimal rootDepthMm) { this.rootDepthMm = rootDepthMm; }
    public BigDecimal getKc() { return kc; }
    public void setKc(BigDecimal kc) { this.kc = kc; }
    public BigDecimal getFFactor() { return fFactor; }
    public void setFFactor(BigDecimal fFactor) { this.fFactor = fFactor; }
    public BigDecimal getSprinklerRateMmH() { return sprinklerRateMmH; }
    public void setSprinklerRateMmH(BigDecimal sprinklerRateMmH) { this.sprinklerRateMmH = sprinklerRateMmH; }
    public BigDecimal getEtcMm() { return etcMm; }
    public void setEtcMm(BigDecimal etcMm) { this.etcMm = etcMm; }
    public BigDecimal getCadMm() { return cadMm; }
    public void setCadMm(BigDecimal cadMm) { this.cadMm = cadMm; }
    public BigDecimal getAfdInitialMm() { return afdInitialMm; }
    public void setAfdInitialMm(BigDecimal afdInitialMm) { this.afdInitialMm = afdInitialMm; }
    public BigDecimal getAfdFinalMm() { return afdFinalMm; }
    public void setAfdFinalMm(BigDecimal afdFinalMm) { this.afdFinalMm = afdFinalMm; }
    public BigDecimal getWaterDeficitMm() { return waterDeficitMm; }
    public void setWaterDeficitMm(BigDecimal waterDeficitMm) { this.waterDeficitMm = waterDeficitMm; }
    public boolean isIrrigationRecommended() { return irrigationRecommended; }
    public void setIrrigationRecommended(boolean irrigationRecommended) { this.irrigationRecommended = irrigationRecommended; }
    public String getNoRecommendationReason() { return noRecommendationReason; }
    public void setNoRecommendationReason(String noRecommendationReason) { this.noRecommendationReason = noRecommendationReason; }
    public BigDecimal getOperatingTimeHours() { return operatingTimeHours; }
    public void setOperatingTimeHours(BigDecimal operatingTimeHours) { this.operatingTimeHours = operatingTimeHours; }
    public ManagementPlanIrrigationSystem getIrrigationSystem() { return irrigationSystem; }
    public void setIrrigationSystem(ManagementPlanIrrigationSystem irrigationSystem) { this.irrigationSystem = irrigationSystem; }
    public String getPivotTimingStatus() { return pivotTimingStatus; }
    public void setPivotTimingStatus(String pivotTimingStatus) { this.pivotTimingStatus = pivotTimingStatus; }
    public Integer getPivotSpeedPercent() { return pivotSpeedPercent; }
    public void setPivotSpeedPercent(Integer pivotSpeedPercent) { this.pivotSpeedPercent = pivotSpeedPercent; }
    public BigDecimal getPivotDepthMm() { return pivotDepthMm; }
    public void setPivotDepthMm(BigDecimal pivotDepthMm) { this.pivotDepthMm = pivotDepthMm; }
    public BigDecimal getPivotLapTimeHours() { return pivotLapTimeHours; }
    public void setPivotLapTimeHours(BigDecimal pivotLapTimeHours) { this.pivotLapTimeHours = pivotLapTimeHours; }
    public LocalDateTime getCalculatedAt() { return calculatedAt; }
    public void setCalculatedAt(LocalDateTime calculatedAt) { this.calculatedAt = calculatedAt; }
    public String getMethodologyId() { return methodologyId; }
    public void setMethodologyId(String methodologyId) { this.methodologyId = methodologyId; }
    public String getMethodologyVersion() { return methodologyVersion; }
    public void setMethodologyVersion(String methodologyVersion) { this.methodologyVersion = methodologyVersion; }
    public int getRevision() { return revision; }
    public void setRevision(int revision) { this.revision = revision; }
    public boolean isCurrent() { return current; }
    public void setCurrent(boolean current) { this.current = current; }
}
