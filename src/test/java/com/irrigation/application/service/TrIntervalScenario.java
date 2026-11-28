package com.irrigation.application.service;

import com.irrigation.application.dto.CalculateWaterBalanceInput;
import com.irrigation.application.dto.ReprocessWaterBalanceInput;
import com.irrigation.application.dto.WaterBalanceOutput;
import com.irrigation.domain.model.Area;
import com.irrigation.domain.model.Crop;
import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.domain.model.ManagementPlan;
import com.irrigation.domain.model.SoilProfile;
import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.BulkDensity;
import com.irrigation.domain.model.valueobjects.GravimetricWaterContent;
import com.irrigation.domain.model.valueobjects.Kc;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.domain.model.valueobjects.RootDepth;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import com.irrigation.support.InMemoryDailyWaterBalanceRepository;
import com.irrigation.support.TestData;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.irrigation.support.TestData.bd;

/**
 * Cenário do anexo da spec water-balance-tr-interval-rule (seção 3), montado sobre o
 * {@link WaterBalanceServiceHarness}: CC = 30 %, PMP = 20 %, D = 1,00, Z = 400 mm (CAD = 40 mm),
 * F = 0,50 (CAD × F = 20 mm), KC = 1,0, taxa de 5 mm/h e plano começando em 15/04/2026.
 *
 * <p>Os dados diários começam em ETP = 8 mm (ETc = 8 mm), P = 0 e IM = 0 e podem ser trocados dia a dia.
 * O IM é gravado pelo auxiliar {@link #setManualIrrigation} e o DH é lido por {@link #deficitOf}, para a
 * renomeação da Fase 9 tocar um ponto só.
 */
final class TrIntervalScenario {

    static final LocalDate PLAN_START = LocalDate.of(2026, 4, 15);

    final WaterBalanceServiceHarness h;

    private TrIntervalScenario(WaterBalanceServiceHarness h) {
        this.h = h;
    }

    /** Cenário com TR do plano e meteorologia/IM padrão (ETP 8, P 0, IM 0) em {@code days} dias a partir do início. */
    static TrIntervalScenario create(int minIrrigationInterval, int days) {
        return create(new InMemoryDailyWaterBalanceRepository(), minIrrigationInterval, days);
    }

    static TrIntervalScenario create(InMemoryDailyWaterBalanceRepository balances, int minIrrigationInterval,
                                     int days) {
        WaterBalanceServiceHarness h = new WaterBalanceServiceHarness(balances);
        Area area = TestData.area();
        h.areas.save(area);
        h.areaId = area.getId();
        h.soil = new SoilProfile(UUID.randomUUID(), "Solo do anexo", null, null,
                new GravimetricWaterContent(bd("30")), new GravimetricWaterContent(bd("20")),
                new BulkDensity(bd("1.0")), null, null, null, null, null, null);
        h.soils.save(h.soil);
        h.crop = new Crop(UUID.randomUUID(), "Cultura do anexo", null, 120, List.of(),
                new Kc(bd("1.0")), new RootDepth(bd("400")));
        h.crops.save(h.crop);
        h.plan = new ManagementPlan(UUID.randomUUID(), h.areaId, h.crop.getId(), h.soil.getId(), PLAN_START,
                new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("5")),
                new MinIrrigationInterval(minIrrigationInterval));
        h.plans.save(h.plan);
        TrIntervalScenario s = new TrIntervalScenario(h);
        for (int i = 0; i < days; i++) {
            s.setDay(date(i), "8", "0", "0");
        }
        return s;
    }

    /** Data do dia {@code index} do plano (0 = 15/04/2026). */
    static LocalDate date(int index) {
        return PLAN_START.plusDays(index);
    }

    /** Data de abril de 2026. */
    static LocalDate april(int dayOfMonth) {
        return LocalDate.of(2026, 4, dayOfMonth);
    }

    void setDay(LocalDate date, String etp, String precipitation, String manualIrrigation) {
        h.weather.upsert(TestData.dailyWeather(h.areaId, date, etp, precipitation));
        setManualIrrigation(date, manualIrrigation);
    }

    /** IM do dia (nome vigente: Irrigação Aplicada). */
    void setManualIrrigation(LocalDate date, String mm) {
        h.irrigation.upsert(TestData.appliedIrrigation(h.areaId, date, mm));
    }

    WaterBalanceOutput calculate(LocalDate date) {
        return h.service.calculate(h.areaId, new CalculateWaterBalanceInput(date, null));
    }

    /** Calcula, em ordem, as datas de {@code from} a {@code to} (inclusivas). */
    void calculateRange(LocalDate from, LocalDate to) {
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            calculate(d);
        }
    }

    /** Reprocessa a partir da data, numa transação simulada. */
    List<WaterBalanceOutput> reprocess(LocalDate from) {
        return h.balances.atomically(() -> h.service.reprocess(h.areaId, new ReprocessWaterBalanceInput(from)));
    }

    DailyWaterBalance stored(LocalDate date) {
        return h.balances.findCurrent(h.areaId, date).orElseThrow();
    }

    boolean recommended(LocalDate date) {
        return stored(date).result().recommended();
    }

    int daysSinceReference(LocalDate date) {
        return stored(date).inputs().cycleContext().daysSinceReference();
    }

    int cycleDay(LocalDate date) {
        return stored(date).inputs().cycleContext().cycleDay().value();
    }

    /** DH do dia (nome vigente: {@code idealIrrigation}). */
    java.math.BigDecimal deficitOf(LocalDate date) {
        return stored(date).result().idealIrrigation();
    }

    String reason(LocalDate date) {
        var reason = stored(date).result().noRecommendationReason();
        return reason == null ? null : reason.name();
    }
}
