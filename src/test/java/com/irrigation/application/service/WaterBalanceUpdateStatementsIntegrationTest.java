package com.irrigation.application.service;

import com.irrigation.support.FixedCurrentUserConfig;
import org.springframework.context.annotation.Import;

import com.irrigation.support.TestUsers;

import com.irrigation.application.dto.CalculateWaterBalanceInput;
import com.irrigation.application.dto.ReprocessWaterBalanceInput;
import com.irrigation.domain.model.Area;
import com.irrigation.domain.model.Crop;
import com.irrigation.domain.model.ManagementPlan;
import com.irrigation.domain.model.SoilProfile;
import com.irrigation.domain.repository.ManualIrrigationRepository;
import com.irrigation.domain.repository.AreaRepository;
import com.irrigation.domain.repository.CropRepository;
import com.irrigation.domain.repository.DailyWeatherRepository;
import com.irrigation.domain.repository.ManagementPlanRepository;
import com.irrigation.domain.repository.SoilProfileRepository;
import com.irrigation.support.PostgresIntegrationTest;
import com.irrigation.support.TestData;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Confere, no PostgreSQL real, que a aplicação não emite {@code UPDATE} em {@code daily_water_balance} além da
 * virada de {@code is_current} de true para false (tarefa 4.3 da spec water-balance-tr-interval-rule).
 *
 * <p>Lê {@code pg_stat_xact_user_tables}, que conta as linhas inseridas e atualizadas pela transação corrente
 * (valores imediatos, sem a defasagem das estatísticas globais). O cálculo e o reprocessamento rodam dentro
 * da mesma transação do teste: o cálculo não pode atualizar nenhuma linha, e o reprocessamento só atualiza as
 * revisões correntes que ele mesmo marca como não correntes. O trigger de imutabilidade do banco recusaria
 * qualquer outra alteração, então um UPDATE indevido também derrubaria a operação.
 */
@Import(FixedCurrentUserConfig.class)
class WaterBalanceUpdateStatementsIntegrationTest extends PostgresIntegrationTest {

    private static final int DAYS = 3;

    @Autowired
    WaterBalanceService service;
    @Autowired
    AreaRepository areas;
    @Autowired
    CropRepository crops;
    @Autowired
    SoilProfileRepository soilProfiles;
    @Autowired
    ManagementPlanRepository plans;
    @Autowired
    DailyWeatherRepository weathers;
    @Autowired
    ManualIrrigationRepository irrigations;
    @Autowired
    PlatformTransactionManager transactionManager;

    @PersistenceContext
    EntityManager entityManager;

    private UUID newScenarioArea() {
        Area area = areas.save(TestData.area(UUID.randomUUID(), "Talhão " + UUID.randomUUID(), "10.50"), TestUsers.USER.getId());
        SoilProfile soil = soilProfiles.save(TestData.scenarioSoilProfile(), TestUsers.USER.getId());
        Crop crop = crops.save(TestData.scenarioCrop(), TestUsers.USER.getId());
        ManagementPlan plan = plans.save(TestData.scenarioPlan(area.getId(), crop.getId(), soil.getId()));
        assertThat(plan.getStartDate()).isEqualTo(TestData.scenarioDate(1));
        TestData.scenarioWeather(area.getId(), DAYS).forEach(weathers::upsert);
        for (int i = 0; i < DAYS; i++) {
            irrigations.upsert(TestData.manualIrrigation(area.getId(), TestData.scenarioDate(i + 1),
                    TestData.SCENARIO_A_MANUAL_IRRIGATION.get(i)));
        }
        return area.getId();
    }

    /** Linhas inseridas e atualizadas em {@code daily_water_balance} pela transação corrente, até agora. */
    private Map<String, Object> transactionCounters() {
        entityManager.flush();
        return jdbc.queryForMap("SELECT n_tup_ins, n_tup_upd, n_tup_del FROM pg_stat_xact_user_tables "
                + "WHERE relname = 'daily_water_balance'");
    }

    @Test
    void calculateUpdatesNothingAndReprocessOnlyFlipsIsCurrent() {
        UUID areaId = newScenarioArea();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            for (int day = 1; day <= DAYS; day++) {
                service.calculate(areaId, new CalculateWaterBalanceInput(TestData.scenarioDate(day), null));
            }
            Map<String, Object> afterCalculate = transactionCounters();
            // três inserts e nenhum UPDATE nem DELETE
            assertThat(((Number) afterCalculate.get("n_tup_ins")).longValue()).isEqualTo(DAYS);
            assertThat(((Number) afterCalculate.get("n_tup_upd")).longValue()).isZero();
            assertThat(((Number) afterCalculate.get("n_tup_del")).longValue()).isZero();

            service.reprocess(areaId, new ReprocessWaterBalanceInput(TestData.scenarioDate(1)));
            Map<String, Object> afterReprocess = transactionCounters();
            // mais três inserts (revisões 2) e exatamente três linhas atualizadas: as revisões 1, que
            // deixaram de ser correntes. Nenhum DELETE.
            assertThat(((Number) afterReprocess.get("n_tup_ins")).longValue()).isEqualTo(2L * DAYS);
            assertThat(((Number) afterReprocess.get("n_tup_upd")).longValue()).isEqualTo(DAYS);
            assertThat(((Number) afterReprocess.get("n_tup_del")).longValue()).isZero();
        });

        // as linhas atualizadas são as revisões 1, e só mudou o is_current
        assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_water_balance WHERE area_id = ? "
                + "AND revision = 1 AND NOT is_current", Integer.class, areaId)).isEqualTo(DAYS);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_water_balance WHERE area_id = ? "
                + "AND revision = 2 AND is_current", Integer.class, areaId)).isEqualTo(DAYS);
    }
}
