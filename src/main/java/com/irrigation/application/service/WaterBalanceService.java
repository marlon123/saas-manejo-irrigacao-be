package com.irrigation.application.service;

import com.irrigation.application.auth.CurrentUser;
import com.irrigation.application.dto.CalculateWaterBalanceInput;
import com.irrigation.application.dto.ReprocessWaterBalanceInput;
import com.irrigation.application.dto.WaterBalanceOutput;
import com.irrigation.application.validation.ViolationCollector;
import com.irrigation.domain.exception.BusinessRuleException;
import com.irrigation.domain.exception.ConflictException;
import com.irrigation.domain.exception.EntityNotFoundException;
import com.irrigation.domain.exception.PreconditionsNotMetException;
import com.irrigation.domain.exception.PreconditionsNotMetException.Code;
import com.irrigation.domain.exception.PreconditionsNotMetException.Precondition;
import com.irrigation.domain.model.ManualIrrigation;
import com.irrigation.domain.model.Crop;
import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.domain.model.DailyWeather;
import com.irrigation.domain.model.ManagementPlan;
import com.irrigation.domain.model.enums.ManagementPlanIrrigationSystem;
import com.irrigation.domain.model.SoilProfile;
import com.irrigation.domain.model.valueobjects.CycleDay;
import com.irrigation.domain.repository.ManualIrrigationRepository;
import com.irrigation.domain.repository.AreaOperationLock;
import com.irrigation.domain.repository.AreaRepository;
import com.irrigation.domain.repository.CropRepository;
import com.irrigation.domain.repository.DailyWaterBalanceRepository;
import com.irrigation.domain.repository.DailyWeatherRepository;
import com.irrigation.domain.repository.ManagementPlanRepository;
import com.irrigation.domain.repository.SoilProfileRepository;
import com.irrigation.domain.waterbalance.CycleContext;
import com.irrigation.domain.waterbalance.PivotDepthTable;
import com.irrigation.domain.waterbalance.PivotTimingCalculator;
import com.irrigation.domain.waterbalance.WaterBalanceCalculator;
import com.irrigation.domain.waterbalance.WaterBalanceInputs;
import com.irrigation.domain.waterbalance.WaterBalanceResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Casos de uso do cálculo do balanço hídrico diário (Req 7, 8, 9, 10, 11, 12 e 15.8).
 *
 * <p>Ordem das verificações do cálculo (Req 11.6, A-03 e A-06):
 * <ol>
 *   <li>formato (400): data obrigatória e {@code cycleDay} recusado quando informado (é derivado do
 *       plano), com as violações acumuladas;</li>
 *   <li>área (404);</li>
 *   <li>bloqueio da área (409 se outra operação a detém);</li>
 *   <li>plano ativo da área: área sem plano ativo (422) e data fora do período do plano ativo (422);
 *       planos inativos são ignorados;</li>
 *   <li>balanço corrente já existente na data (422);</li>
 *   <li>pré-condições de dados, agregadas em uma única resposta 422: meteorologia, Irrigação Manual
 *       (zero conta como presente), campos do solo e campos da cultura;</li>
 *   <li>lacuna de histórico do plano (422 com a primeira data sem balanço corrente do próprio plano, desde o
 *       início do plano);</li>
 *   <li>cálculo pelo {@link WaterBalanceCalculator} e gravação como revisão 1 corrente.</li>
 * </ol>
 *
 * <p>Cada plano é uma cadeia independente (metodologia 5.0). O Primeiro_Dia_do_Plano é a data de início do
 * plano ativo. Nesse dia AFDi = CAD × F, sem ler nenhum balanço anterior; nos demais, AFDi é a AFDf corrente do
 * dia anterior do mesmo plano, sem arredondamento. A recomendação usa apenas o TR
 * do plano e o DH (metodologia 3.0). O LA do dia (IM + DH quando recomendado) é gravado junto ao balanço;
 * o LA persistido do dia anterior alimenta o Op3 do dia corrente, zerado no cycleDay = 1 de qualquer
 * plano. Os valores são gravados sem arredondamento: o arredondamento de apresentação só ocorre ao montar
 * {@link WaterBalanceOutput}. Qualquer falha desfaz a transação, então nada parcial é mantido.
 */
@Service
public class WaterBalanceService {

    private static final Logger log = LoggerFactory.getLogger(WaterBalanceService.class);
    private static final String AREA = "Área";
    private static final int FIRST_REVISION = 1;

    private final AreaRepository areas;
    private final ManagementPlanRepository plans;
    private final SoilProfileRepository soilProfiles;
    private final CropRepository crops;
    private final DailyWeatherRepository weatherRepository;
    private final ManualIrrigationRepository irrigationRepository;
    private final DailyWaterBalanceRepository balances;
    private final AreaOperationLock areaLock;
    private final WaterBalanceCalculator calculator;
    private final PivotTimingCalculator pivotCalculator;
    private final Clock clock;
    private final CurrentUser currentUser;

    public WaterBalanceService(AreaRepository areas, ManagementPlanRepository plans,
                               SoilProfileRepository soilProfiles, CropRepository crops,
                               DailyWeatherRepository weatherRepository,
                               ManualIrrigationRepository irrigationRepository,
                               DailyWaterBalanceRepository balances, AreaOperationLock areaLock,
                               Clock clock, CurrentUser currentUser) {
        this.currentUser = currentUser;
        this.areas = areas;
        this.plans = plans;
        this.soilProfiles = soilProfiles;
        this.crops = crops;
        this.weatherRepository = weatherRepository;
        this.irrigationRepository = irrigationRepository;
        this.balances = balances;
        this.areaLock = areaLock;
        this.calculator = new WaterBalanceCalculator();
        this.pivotCalculator = new PivotTimingCalculator(PivotDepthTable.standard());
        this.clock = clock;
    }

    /** Calcula e grava o balanço hídrico da área na data, como revisão 1 corrente (Req 7.1 a 7.9). */
    @Transactional
    public WaterBalanceOutput calculate(UUID areaId, CalculateWaterBalanceInput input) {
        // 1. Formato (400)
        ViolationCollector v = new ViolationCollector();
        v.require("areaId", areaId);
        LocalDate date = null;
        if (input == null) {
            v.add("date", "é obrigatório");
        } else {
            date = v.require("date", input.date());
            // O dia do ciclo é derivado do plano: qualquer valor enviado é recusado (PA-04, DD-05),
            // acumulado com as demais violações de formato.
            if (input.cycleDay() != null) {
                v.add("cycleDay", "é derivado do plano de manejo e não deve ser informado");
            }
        }
        v.throwIfAny();

        // 2. Área (404)
        if (!areas.existsByIdAndOwner(areaId, currentUser.ownerId())) {
            throw new EntityNotFoundException(AREA, areaId);
        }

        // 3. Bloqueio da área (409)
        if (!areaLock.tryLock(areaId)) {
            throw new ConflictException("Já existe um cálculo ou reprocessamento em andamento para a área "
                    + areaId + ". Tente novamente em instantes");
        }

        // 4. Plano ativo da área, com a data no período dele (422)
        ManagementPlan plan = resolveActivePlan(areaId, date);

        // 5. Duplicidade (Req 11.7)
        if (balances.findCurrent(areaId, date).isPresent()) {
            throw new BusinessRuleException("A data " + date + " já foi calculada para a área " + areaId
                    + ". Use o reprocessamento para recalcular");
        }

        // 6. Pré-condições de dados, agregadas (Req 11.1 a 11.5)
        DayData data = loadDayData(areaId, date, plan);
        SoilProfile soil = data.soil();
        Crop crop = data.crop();

        // 7. Histórico do plano (Req 7.8 e 8.4; cadeia independente por plano, metodologia 5.0).
        // No primeiro dia do plano AFDi = CAD × F e nenhum balanço anterior é lido. Nos demais dias, a cadeia
        // exige balanço corrente do próprio plano em todos os dias desde o início do plano.
        LocalDate planStart = plan.getStartDate();
        boolean firstDayOfPlan = date.equals(planStart);
        BigDecimal previousAfdFinal = null;
        BigDecimal previousDayAppliedDepth = BigDecimal.ZERO;
        if (!firstDayOfPlan) {
            LocalDate previousDay = date.minusDays(1);
            Optional<LocalDate> gap = balances.firstMissingDateForPlan(areaId, plan.getId(), planStart, previousDay);
            if (gap.isPresent()) {
                throw new BusinessRuleException("Não há balanço calculado do plano " + plan.getId()
                        + " para a data " + gap.get()
                        + ". Calcule os dias anteriores em ordem a partir do início do plano (" + planStart + ")");
            }
            DailyWaterBalance previous = balances.findCurrent(areaId, previousDay)
                    .filter(b -> b.managementPlanId().equals(plan.getId()))
                    .orElseThrow(() -> new BusinessRuleException("Não há balanço calculado do plano "
                            + plan.getId() + " para a data " + previousDay));
            previousAfdFinal = previous.result().afdFinal();
            // cycleDay > 1 aqui: o LA persistido do dia anterior do mesmo plano alimenta o Op3.
            previousDayAppliedDepth = previous.result().appliedDepth();
        }

        // 8. Cálculo e gravação
        WaterBalanceInputs inputs = buildInputs(data, plan, firstDayOfPlan, previousAfdFinal,
                previousDayAppliedDepth, buildCycleContext(plan, date));
        WaterBalanceResult result = applyOperatingTime(plan.getIrrigationSystem(),
                calculator.calculate(inputs), pivotCalculator);

        Instant calculatedAt = clock.instant();
        DailyWaterBalance saved = balances.insert(new DailyWaterBalance(
                UUID.randomUUID(), areaId, date, crop.getId(), soil.getId(), plan.getId(),
                inputs, result, calculatedAt,
                WaterBalanceCalculator.METHODOLOGY_ID, WaterBalanceCalculator.METHODOLOGY_VERSION,
                FIRST_REVISION, true));
        log.info("Balanço hídrico calculado: areaId={}, date={}, recommended={}, irrigationSystem={}, pivotStatus={}",
                areaId, date, result.recommended(), result.irrigationSystem(),
                result.pivotTiming() == null ? null : result.pivotTiming().status());
        return WaterBalanceOutput.from(saved);
    }

    /**
     * Reprocessa a cadeia de balanços a partir da data inicial, tudo-ou-nada (Req 13, DD-02).
     *
     * <p>Ordem: formato (400), área (404), bloqueio (409), data inicial com revisão corrente (422). O plano de cada
     * dia é o gravado no balanço (ativo ou não) e cada plano é uma cadeia independente: o primeiro dia do plano
     * parte de CAD × F e os demais exigem o dia anterior do mesmo plano.
     * Calcula em memória a data inicial e todas as datas posteriores que já têm revisão corrente, com
     * cadastros, meteorologia e Irrigação Manual atuais. Qualquer pré-condição violada aborta com 422 e a
     * data violadora, sem gravar nada. Em sucesso, na mesma transação, marca as correntes como não
     * correntes e insere as revisões n+1. Dias nunca calculados não são calculados.
     *
     * @return as novas revisões, em ordem cronológica
     */
    @Transactional
    public List<WaterBalanceOutput> reprocess(UUID areaId, ReprocessWaterBalanceInput input) {
        // 1. Formato (400)
        ViolationCollector v = new ViolationCollector();
        v.require("areaId", areaId);
        LocalDate startDate = null;
        if (input == null) {
            v.add("date", "é obrigatório");
        } else {
            startDate = v.require("date", input.date());
        }
        v.throwIfAny();

        // 2. Área (404)
        if (!areas.existsByIdAndOwner(areaId, currentUser.ownerId())) {
            throw new EntityNotFoundException(AREA, areaId);
        }

        // 3. Bloqueio da área (409)
        if (!areaLock.tryLock(areaId)) {
            throw new ConflictException("Já existe um cálculo ou reprocessamento em andamento para a área "
                    + areaId + ". Tente novamente em instantes");
        }

        // 4. Data inicial com revisão corrente (Req 13.7)
        List<DailyWaterBalance> chain = balances.findCurrentFrom(areaId, startDate);
        if (chain.isEmpty() || !chain.get(0).date().equals(startDate)) {
            throw new BusinessRuleException("A data " + startDate + " não foi calculada para a área " + areaId
                    + ". O reprocessamento exige uma data com balanço corrente");
        }

        // 5. Cadeia inteira em memória (Req 13.1 a 13.4)
        Instant calculatedAt = clock.instant();
        List<DailyWaterBalance> revisions = new ArrayList<>(chain.size());
        DailyWaterBalance previousNew = null;
        for (DailyWaterBalance old : chain) {
            LocalDate date = old.date();
            // O plano de cada dia é o gravado no balanço substituído, ativo ou não (o histórico de planos
            // inativos continua reprocessável). Cada plano é uma cadeia independente.
            ManagementPlan plan = plans.findById(old.managementPlanId())
                    .orElseThrow(() -> new EntityNotFoundException("Plano de manejo", old.managementPlanId()));
            DayData data = loadDayData(areaId, date, plan);

            boolean firstDayOfPlan = date.equals(plan.getStartDate());
            BigDecimal previousAfdFinal = null;
            BigDecimal previousDayAppliedDepth = BigDecimal.ZERO;
            if (!firstDayOfPlan) {
                LocalDate previousDay = date.minusDays(1);
                DailyWaterBalance previous;
                if (previousNew != null) {
                    // dentro do reprocessamento, o dia anterior precisa ser a revisão nova do mesmo plano
                    if (!previousNew.date().equals(previousDay)
                            || !previousNew.managementPlanId().equals(plan.getId())) {
                        throw new BusinessRuleException("Não há balanço calculado do plano " + plan.getId()
                                + " para a data " + previousDay + ", necessário para reprocessar a data " + date);
                    }
                    previous = previousNew;
                } else {
                    previous = balances.findCurrent(areaId, previousDay)
                            .filter(b -> b.managementPlanId().equals(plan.getId()))
                            .orElseThrow(() -> new BusinessRuleException("Não há balanço calculado do plano "
                                    + plan.getId() + " para a data " + previousDay
                                    + ", necessário para reprocessar a partir de " + date));
                }
                previousAfdFinal = previous.result().afdFinal();
                previousDayAppliedDepth = previous.result().appliedDepth();
            }
            WaterBalanceInputs inputs = buildInputs(data, plan, firstDayOfPlan, previousAfdFinal,
                    previousDayAppliedDepth, buildCycleContext(plan, date));
            WaterBalanceResult result = applyOperatingTime(plan.getIrrigationSystem(),
                    calculator.calculate(inputs), pivotCalculator);
            // O LA gravado pela metodologia 3.0 ou posterior é o fato da irrigação: a revisão nova
            // o copia, mesmo recalculando o DH. Linhas anteriores (LA nulo, lido como 0) recebem o
            // LA calculado agora, primeira vez em que o fato é registrado.
            if (laAlreadyRecorded(old)) {
                result = result.withAppliedDepth(old.result().appliedDepth());
            }
            previousNew = new DailyWaterBalance(
                    UUID.randomUUID(), areaId, date, data.crop().getId(), data.soil().getId(), plan.getId(),
                    inputs, result, calculatedAt,
                    WaterBalanceCalculator.METHODOLOGY_ID, WaterBalanceCalculator.METHODOLOGY_VERSION,
                    old.revision() + 1, true);
            revisions.add(previousNew);
        }

        // 6. Gravação: marca as correntes como não correntes e insere as novas, na mesma transação
        balances.markNotCurrent(areaId, startDate);
        List<DailyWaterBalance> saved = balances.insertAll(revisions);
        log.info("Balanço hídrico reprocessado: areaId={}, from={}, days={}", areaId, startDate, saved.size());
        return saved.stream().map(WaterBalanceOutput::from).toList();
    }

    /** Dados atuais de um dia, já validados contra as pré-condições do Req 11. */
    private record DayData(DailyWeather weather, ManualIrrigation irrigation, SoilProfile soil, Crop crop) {
    }

    /**
     * Carrega meteorologia, Irrigação Manual, solo e cultura do plano e verifica as pré-condições de dados
     * (Req 11.1 a 11.5), agregando todas as faltas em uma única {@link PreconditionsNotMetException}.
     */
    private DayData loadDayData(UUID areaId, LocalDate date, ManagementPlan plan) {
        Optional<DailyWeather> weather = weatherRepository.findByAreaAndDate(areaId, date);
        Optional<ManualIrrigation> irrigation = irrigationRepository.findByAreaAndDate(areaId, date);
        SoilProfile soil = soilProfiles.findByIdAndOwner(plan.getSoilProfileId(), currentUser.ownerId())
                .orElseThrow(() -> new EntityNotFoundException("Solo", plan.getSoilProfileId()));
        Crop crop = crops.findByIdAndOwner(plan.getCropId(), currentUser.ownerId())
                .orElseThrow(() -> new EntityNotFoundException("Cultura", plan.getCropId()));

        List<Precondition> missing = new ArrayList<>();
        if (weather.isEmpty()) {
            missing.add(new Precondition(Code.WEATHER_MISSING,
                    "Não há meteorologia diária (ETP e precipitação) da área na data " + date));
        }
        if (irrigation.isEmpty()) {
            missing.add(new Precondition(Code.MANUAL_IRRIGATION_MISSING,
                    "Não há Irrigação Manual da área na data " + date));
        }
        List<String> soilFields = new ArrayList<>();
        if (soil.getFieldCapacityGravimetric() == null) {
            soilFields.add("fieldCapacityGravimetric");
        }
        if (soil.getPermanentWiltingPointGravimetric() == null) {
            soilFields.add("permanentWiltingPointGravimetric");
        }
        if (soil.getBulkDensity() == null) {
            soilFields.add("bulkDensity");
        }
        if (!soilFields.isEmpty()) {
            missing.add(new Precondition(Code.SOIL_FIELDS_MISSING,
                    "O solo do plano não tem valor para: " + String.join(", ", soilFields), soilFields));
        }
        List<String> cropFields = new ArrayList<>();
        if (crop.getKc() == null) {
            cropFields.add("kc");
        }
        if (crop.getRootDepth() == null) {
            cropFields.add("rootDepth");
        }
        if (!cropFields.isEmpty()) {
            missing.add(new Precondition(Code.CROP_FIELDS_MISSING,
                    "A cultura do plano não tem valor para: " + String.join(", ", cropFields), cropFields));
        }
        if (!missing.isEmpty()) {
            throw new PreconditionsNotMetException(date, missing);
        }
        return new DayData(weather.get(), irrigation.get(), soil, crop);
    }

    /** Monta as entradas do calculador a partir dos dados do dia e do plano. */
    private static WaterBalanceInputs buildInputs(DayData data, ManagementPlan plan, boolean firstDayOfPlan,
                                                  BigDecimal previousAfdFinal, BigDecimal previousDayAppliedDepth,
                                                  CycleContext cycleContext) {
        return new WaterBalanceInputs(
                data.weather().getEtp(),
                data.weather().getPrecipitation(),
                data.irrigation().getDepth(),
                data.soil().getFieldCapacityGravimetric(),
                data.soil().getPermanentWiltingPointGravimetric(),
                data.soil().getBulkDensity(),
                data.crop().getRootDepth(),
                data.crop().getKc(),
                plan.getAvailabilityFactor(),
                plan.getSprinklerRate(),
                firstDayOfPlan,
                previousAfdFinal,
                previousDayAppliedDepth,
                cycleContext);
    }

    /**
     * Deriva o contexto do ciclo: {@code cycleDay = data − início do plano + 1} e o TR do plano.
     */
    private static CycleContext buildCycleContext(ManagementPlan plan, LocalDate date) {
        long cycleDay = ChronoUnit.DAYS.between(plan.getStartDate(), date) + 1;
        return new CycleContext(new CycleDay((int) cycleDay), plan.getMinIrrigationInterval());
    }

    /**
     * Grava o sistema de irrigação do plano do dia no resultado e, em plano de pivô central com dia
     * recomendado, substitui o tempo de funcionamento pelo tempo de volta da tabela do pivô. Nos demais
     * casos o resultado só ganha o sistema gravado. Não usa a taxa do aspersor nem a eficiência da área.
     */
    static WaterBalanceResult applyOperatingTime(ManagementPlanIrrigationSystem system,
                                                 WaterBalanceResult result,
                                                 PivotTimingCalculator pivotCalculator) {
        WaterBalanceResult recorded = result.withIrrigationSystem(system);
        if (system == ManagementPlanIrrigationSystem.CENTER_PIVOT && recorded.recommended()) {
            return recorded.withPivotTiming(pivotCalculator.select(recorded.waterDeficit()));
        }
        return recorded;
    }

    /**
     * Indica se o balanço substituído já tinha LA gravado (metodologia 3.0 ou posterior): nessas
     * revisões o fato da irrigação foi registrado e não pode ser recalculado.
     */
    static boolean laAlreadyRecorded(DailyWaterBalance old) {
        try {
            return new BigDecimal(old.methodologyVersion()).compareTo(new BigDecimal("3")) >= 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * Resolve o plano do cálculo: o plano ativo da área, desde que a data esteja no período dele
     * (início e fim inclusivos). Área sem plano ativo: 422. Data fora do período do plano ativo: 422.
     * Planos inativos são ignorados, mesmo que cubram a data.
     */
    private ManagementPlan resolveActivePlan(UUID areaId, LocalDate date) {
        ManagementPlan active = plans.findActiveByArea(areaId)
                .orElseThrow(() -> new BusinessRuleException("A área " + areaId
                        + " não possui plano de manejo ativo"));
        if (date.isBefore(active.getStartDate()) || date.isAfter(active.getEndDate())) {
            throw new BusinessRuleException("A data " + date + " está fora do período do plano de manejo ativo "
                    + active.getId() + " (" + active.getStartDate() + " a " + active.getEndDate() + ")");
        }
        return active;
    }

}
