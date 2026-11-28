package com.irrigation.infrastructure.persistence.repository;

import com.irrigation.domain.model.Area;
import com.irrigation.domain.model.Crop;
import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.domain.model.ManagementPlan;
import com.irrigation.domain.model.SoilProfile;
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
import com.irrigation.domain.repository.AreaRepository;
import com.irrigation.domain.repository.CropRepository;
import com.irrigation.domain.repository.DailyWaterBalanceRepository;
import com.irrigation.domain.repository.ManagementPlanRepository;
import com.irrigation.domain.repository.SoilProfileRepository;
import com.irrigation.domain.waterbalance.CycleContext;
import com.irrigation.domain.waterbalance.NoRecommendationReason;
import com.irrigation.domain.waterbalance.WaterBalanceInputs;
import com.irrigation.domain.waterbalance.WaterBalanceResult;
import com.irrigation.support.PostgresIntegrationTest;
import com.irrigation.support.TestData;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.irrigation.support.TestData.bd;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Consulta de referência do intervalo mínimo de rega, {@code findLastRecommendedDate(planId, before)}, contra
 * o PostgreSQL real (tarefa 4.3 da spec water-balance-tr-interval-rule).
 *
 * <p>Só a recomendação conta: a consulta ignora revisões não correntes, outro plano, dias com
 * {@code irrigation_recommended = false} (mesmo com IM e DH positivos gravados no snapshot) e a própria
 * data limite (estritamente anterior). Também confere que o plano de execução usa o índice parcial
 * {@code idx_daily_water_balance_plan_recommended}.
 */
class LastRecommendedDateIntegrationTest extends PostgresIntegrationTest {

    private static final LocalDate DAY = LocalDate.of(2026, 1, 1);
    private static final String PARTIAL_INDEX = "idx_daily_water_balance_plan_recommended";

    @Autowired
    AreaRepository areas;
    @Autowired
    CropRepository crops;
    @Autowired
    SoilProfileRepository soilProfiles;
    @Autowired
    ManagementPlanRepository plans;
    @Autowired
    DailyWaterBalanceRepository balances;
    @Autowired
    PlatformTransactionManager transactionManager;

    private record Fixture(UUID areaId, UUID cropId, UUID soilId, ManagementPlan planA, ManagementPlan planB) {
    }

    /** Área com o plano A (DAY a DAY + 9) e o plano B (a partir de DAY + 10). */
    private Fixture fixture() {
        Area area = areas.save(TestData.area(UUID.randomUUID(), "Talhão " + UUID.randomUUID(), "10.50"));
        Crop crop = crops.save(TestData.crop());
        SoilProfile soil = soilProfiles.save(TestData.soilProfile());
        ManagementPlan a = TestData.managementPlan(area.getId(), crop.getId(), soil.getId(), DAY);
        a.close(DAY.plusDays(9));
        a = plans.save(a);
        ManagementPlan b = plans.save(
                TestData.managementPlan(area.getId(), crop.getId(), soil.getId(), DAY.plusDays(10)));
        return new Fixture(area.getId(), crop.getId(), soil.getId(), a, b);
    }

    /**
     * Balanço de dia posterior ao primeiro. Os dias não recomendados gravam IM e DH positivos para provar que
     * a consulta não os usa.
     */
    private DailyWaterBalance balance(Fixture f, ManagementPlan plan, int dayOffset, int revision, boolean current,
                                      boolean recommended) {
        BigDecimal afdInitial = bd("20");
        BigDecimal afdFinal = bd("-12");
        BigDecimal im = recommended ? bd("0") : bd("55");
        WaterBalanceInputs inputs = new WaterBalanceInputs(
                new EtpDepth(bd("8")), new PrecipitationDepth(bd("0")), new AppliedIrrigationDepth(im),
                new GravimetricWaterContent(bd("30")), new GravimetricWaterContent(bd("20")),
                new BulkDensity(bd("1.0")), new RootDepth(bd("400")), new Kc(bd("1.0")),
                new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("5")), false, afdInitial,
                new CycleContext(new CycleDay(dayOffset + 1), new MinIrrigationInterval(1), 0));
        WaterBalanceResult result = new WaterBalanceResult(bd("8"), bd("40"), afdInitial, afdFinal, bd("32"),
                recommended, recommended ? null : NoRecommendationReason.MIN_IRRIGATION_INTERVAL_NOT_REACHED,
                recommended ? bd("6.4") : BigDecimal.ZERO);
        return new DailyWaterBalance(UUID.randomUUID(), f.areaId(), DAY.plusDays(dayOffset), f.cropId(),
                f.soilId(), plan.getId(), inputs, result, TestData.fixedClock().instant(), "water-balance", "2.0",
                revision, current);
    }

    @Test
    void returnsTheLatestCurrentRecommendedDateStrictlyBeforeTheLimit() {
        Fixture f = fixture();
        balances.insertAll(List.of(
                balance(f, f.planA(), 1, 1, true, true),
                balance(f, f.planA(), 3, 1, true, true),
                // 4: sem recomendação, com IM = 55 e DH = 32 gravados: não conta
                balance(f, f.planA(), 4, 1, true, false),
                // 5: a revisão 1 recomendava, mas deixou de ser corrente; a corrente (revisão 2) não recomenda
                balance(f, f.planA(), 5, 1, false, true),
                balance(f, f.planA(), 5, 2, true, false),
                // 7: recomendado, mas de outro plano (B) na mesma área
                balance(f, f.planB(), 10, 1, true, true)));

        assertThat(balances.findLastRecommendedDate(f.planA().getId(), DAY.plusDays(9))).contains(DAY.plusDays(3));
        // a data limite é exclusiva: em 3 não conta o dia 3
        assertThat(balances.findLastRecommendedDate(f.planA().getId(), DAY.plusDays(3))).contains(DAY.plusDays(1));
        assertThat(balances.findLastRecommendedDate(f.planA().getId(), DAY.plusDays(4))).contains(DAY.plusDays(3));
        // antes do primeiro dia recomendado: vazio
        assertThat(balances.findLastRecommendedDate(f.planA().getId(), DAY.plusDays(1))).isEmpty();
        // o plano B só enxerga as próprias recomendações
        assertThat(balances.findLastRecommendedDate(f.planB().getId(), DAY.plusDays(10))).isEmpty();
        assertThat(balances.findLastRecommendedDate(f.planB().getId(), DAY.plusDays(11))).contains(DAY.plusDays(10));
    }

    @Test
    void isEmptyWhenThePlanHasNoRecommendedBalance() {
        Fixture f = fixture();
        balances.insertAll(List.of(
                balance(f, f.planA(), 1, 1, true, false),
                balance(f, f.planA(), 2, 1, true, false),
                balance(f, f.planA(), 3, 1, false, true)));

        assertThat(balances.findLastRecommendedDate(f.planA().getId(), DAY.plusDays(9))).isEmpty();
        assertThat(balances.findLastRecommendedDate(UUID.randomUUID(), DAY.plusDays(9))).isEmpty();
    }

    @Test
    void theExecutionPlanUsesThePartialIndex() {
        Fixture f = fixture();
        balances.insert(balance(f, f.planA(), 1, 1, true, true));
        // Volume: copia a linha em 4.000 datas seguintes, com um dia recomendado a cada 5. As colunas vêm do
        // catálogo, para o teste não depender da lista de colunas da tabela.
        List<String> columns = jdbc.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_name = 'daily_water_balance' ORDER BY ordinal_position", String.class);
        String insertList = String.join(", ", columns);
        String selectList = columns.stream().map(c -> switch (c) {
            case "id" -> "gen_random_uuid()";
            case "balance_date" -> "balance_date + g.n";
            case "irrigation_recommended" -> "(g.n % 5 = 0)";
            default -> c;
        }).collect(Collectors.joining(", "));
        jdbc.update("INSERT INTO daily_water_balance (" + insertList + ") SELECT " + selectList
                + " FROM daily_water_balance, generate_series(1, 4000) AS g(n) WHERE area_id = ?", f.areaId());
        jdbc.execute("ANALYZE daily_water_balance");

        List<String> plan = new TransactionTemplate(transactionManager).execute(status -> {
            jdbc.execute("SET LOCAL enable_seqscan = off");
            return jdbc.queryForList("EXPLAIN SELECT MAX(balance_date) FROM daily_water_balance "
                    + "WHERE management_plan_id = ? AND is_current = true AND irrigation_recommended = true "
                    + "AND balance_date < ?", String.class, f.planA().getId(), java.sql.Date.valueOf(DAY.plusDays(3000)));
        });

        assertThat(String.join("\n", plan)).contains(PARTIAL_INDEX);
        // e a consulta de verdade responde com o último dia recomendado antes do limite: a cópia n = 2995
        // fica em DAY + 1 + 2995 (a seguinte, n = 3000, cai em DAY + 3001, depois do limite)
        assertThat(balances.findLastRecommendedDate(f.planA().getId(), DAY.plusDays(3000)))
                .contains(DAY.plusDays(2996));
    }
}
