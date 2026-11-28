package com.irrigation.infrastructure.persistence.mapper;

import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.domain.model.valueobjects.AppliedIrrigationDepth;
import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.BulkDensity;
import com.irrigation.domain.model.valueobjects.CycleDay;
import com.irrigation.domain.model.valueobjects.EtpDepth;
import com.irrigation.domain.model.valueobjects.GravimetricWaterContent;
import com.irrigation.domain.model.valueobjects.Kc;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.domain.model.valueobjects.PrecipitationDepth;
import com.irrigation.domain.model.valueobjects.RootDepth;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import com.irrigation.domain.waterbalance.CycleContext;
import com.irrigation.domain.waterbalance.NoRecommendationReason;
import com.irrigation.domain.waterbalance.WaterBalanceInputs;
import com.irrigation.domain.waterbalance.WaterBalanceResult;
import com.irrigation.infrastructure.persistence.entity.DailyWaterBalanceEntity;
import org.springframework.stereotype.Component;

import java.time.ZoneOffset;

/**
 * Converte entre {@link DailyWaterBalanceEntity} (persistência) e {@link DailyWaterBalance} (domínio).
 *
 * <p>A tabela não tem colunas para {@code firstDayOfFirstPlan} nem {@code previousAfdFinal}. Elas são
 * reconstruídas sem perda: o primeiro dia do primeiro plano é o único caso com motivo
 * {@link NoRecommendationReason#FIRST_DAY_OF_FIRST_CYCLE}, e nos demais dias a AFDi é, por
 * definição, a AFDf anterior. Na gravação, essas duas entradas não são persistidas.
 *
 * <p>O contexto do ciclo é gravado em {@code cycle_day}, {@code min_irrigation_interval_days} e
 * {@code days_since_reference}. Balanço legado (V6, {@code cycle_day} nulo) é lido com contexto nulo e o
 * {@code cycle_day_tr} antigo não é exposto. A gravação de balanço sem contexto lança
 * {@link IllegalStateException}.
 */
@Component
public class DailyWaterBalancePersistenceMapper {

    public DailyWaterBalance toDomain(DailyWaterBalanceEntity entity) {
        NoRecommendationReason reason = entity.getNoRecommendationReason() == null
                ? null
                : NoRecommendationReason.valueOf(entity.getNoRecommendationReason());
        boolean firstDay = reason == NoRecommendationReason.FIRST_DAY_OF_FIRST_CYCLE;

        WaterBalanceInputs inputs = new WaterBalanceInputs(
                new EtpDepth(entity.getEtpMm()),
                new PrecipitationDepth(entity.getPrecipitationMm()),
                new AppliedIrrigationDepth(entity.getAppliedIrrigationMm()),
                new GravimetricWaterContent(entity.getFieldCapacityPct()),
                new GravimetricWaterContent(entity.getWiltingPointPct()),
                new BulkDensity(entity.getBulkDensityGCm3()),
                new RootDepth(entity.getRootDepthMm()),
                new Kc(entity.getKc()),
                new AvailabilityFactor(entity.getFFactor()),
                new SprinklerRate(entity.getSprinklerRateMmH()),
                firstDay,
                firstDay ? null : entity.getAfdInitialMm(),
                toCycleContext(entity));

        WaterBalanceResult result = new WaterBalanceResult(
                entity.getEtcMm(),
                entity.getCadMm(),
                entity.getAfdInitialMm(),
                entity.getAfdFinalMm(),
                entity.getIdealIrrigationMm(),
                entity.isIrrigationRecommended(),
                reason,
                entity.getOperatingTimeHours());

        return new DailyWaterBalance(
                entity.getId(),
                entity.getAreaId(),
                entity.getBalanceDate(),
                entity.getCropId(),
                entity.getSoilProfileId(),
                entity.getManagementPlanId(),
                inputs,
                result,
                entity.getCalculatedAt().toInstant(ZoneOffset.UTC),
                entity.getMethodologyId(),
                entity.getMethodologyVersion(),
                entity.getRevision(),
                entity.isCurrent());
    }

    /** Balanço legado (sem {@code cycle_day}) devolve contexto nulo e ignora {@code cycle_day_tr}. */
    private static CycleContext toCycleContext(DailyWaterBalanceEntity entity) {
        if (entity.getCycleDay() == null) {
            return null;
        }
        return new CycleContext(
                new CycleDay(entity.getCycleDay()),
                new MinIrrigationInterval(entity.getMinIrrigationIntervalDays()),
                entity.getDaysSinceReference());
    }

    public DailyWaterBalanceEntity toEntity(DailyWaterBalance balance) {
        WaterBalanceInputs in = balance.inputs();
        WaterBalanceResult out = balance.result();

        DailyWaterBalanceEntity entity = DailyWaterBalanceEntity.newInstance();
        entity.setId(balance.id());
        entity.setAreaId(balance.areaId());
        entity.setBalanceDate(balance.date());
        entity.setCropId(balance.cropId());
        entity.setSoilProfileId(balance.soilProfileId());
        entity.setManagementPlanId(balance.managementPlanId());
        CycleContext context = in.cycleContext();
        if (context == null) {
            throw new IllegalStateException("Balanço sem contexto do ciclo não pode ser gravado");
        }
        // cycle_day_tr (legado) não é gravado: a constraint de origem única exige só um dos dois formatos
        entity.setCycleDay(context.cycleDay().value());
        entity.setMinIrrigationIntervalDays(context.minIrrigationInterval().value());
        entity.setDaysSinceReference(context.daysSinceReference());

        entity.setEtpMm(in.etp().value());
        entity.setPrecipitationMm(in.precipitation().value());
        entity.setAppliedIrrigationMm(in.appliedIrrigation().value());
        entity.setFieldCapacityPct(in.fieldCapacity().value());
        entity.setWiltingPointPct(in.permanentWiltingPoint().value());
        entity.setBulkDensityGCm3(in.bulkDensity().value());
        entity.setRootDepthMm(in.rootDepth().value());
        entity.setKc(in.kc().value());
        entity.setFFactor(in.availabilityFactor().value());
        entity.setSprinklerRateMmH(in.sprinklerRate().value());

        entity.setEtcMm(out.etc());
        entity.setCadMm(out.cad());
        entity.setAfdInitialMm(out.afdInitial());
        entity.setAfdFinalMm(out.afdFinal());
        entity.setIdealIrrigationMm(out.idealIrrigation());
        entity.setIrrigationRecommended(out.recommended());
        entity.setNoRecommendationReason(
                out.noRecommendationReason() == null ? null : out.noRecommendationReason().name());
        entity.setOperatingTimeHours(out.operatingTimeHours());

        entity.setCalculatedAt(java.time.LocalDateTime.ofInstant(balance.calculatedAt(), ZoneOffset.UTC));
        entity.setMethodologyId(balance.methodologyId());
        entity.setMethodologyVersion(balance.methodologyVersion());
        entity.setRevision(balance.revision());
        entity.setCurrent(balance.current());
        return entity;
    }
}
