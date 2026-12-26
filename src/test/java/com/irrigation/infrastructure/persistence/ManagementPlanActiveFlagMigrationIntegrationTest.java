package com.irrigation.infrastructure.persistence;

import com.irrigation.support.PostgresIntegrationTest;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Migração V11 para V12 (spec water-balance-plan-chain-independence, Requisito 6).
 *
 * <p>Cada teste usa um banco próprio no mesmo container: migra até a V11, insere planos e balanços e migra
 * até a V12. Verifica o preenchimento de {@code end_date}, a flag {@code active = false} em todos os planos,
 * o índice único parcial de plano ativo e que nenhum balanço muda.
 */
class ManagementPlanActiveFlagMigrationIntegrationTest extends PostgresIntegrationTest {

    private String url;
    private JdbcTemplate db;
    private final UUID areaId = UUID.randomUUID();
    private final UUID otherAreaId = UUID.randomUUID();
    private final UUID soilId = UUID.randomUUID();
    private final UUID cropId = UUID.randomUUID();

    @BeforeEach
    void createIsolatedDatabase() {
        String name = "v12_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE DATABASE " + name);
        url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + name);
        db = new JdbcTemplate(new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()));
    }

    private void migrateTo(String target) {
        Flyway.configure()
                .dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target(target)
                .load()
                .migrate();
    }

    private void insertCatalog() {
        db.update("INSERT INTO areas (id, name) VALUES (?, 'Talhão A')", areaId);
        db.update("INSERT INTO areas (id, name) VALUES (?, 'Talhão B')", otherAreaId);
        db.update("INSERT INTO soil_profiles (id, soil_type, bulk_density, field_capacity_gravimetric_pct, "
                + "permanent_wilting_point_gravimetric_pct) VALUES (?, 'Argiloso', 1.200, 30, 15)", soilId);
        db.update("INSERT INTO crops (id, name, kc, root_depth_mm) VALUES (?, 'Milho', 0.80, 400)", cropId);
    }

    private UUID insertPlan(UUID area, String start, String end) {
        UUID id = UUID.randomUUID();
        db.update("INSERT INTO management_plans (id, area_id, crop_id, soil_profile_id, start_date, end_date, "
                        + "f_factor, sprinkler_rate_mm_h, min_irrigation_interval_days, irrigation_system) "
                        + "VALUES (?, ?, ?, ?, ?::date, ?::date, 0.5, 6, 4, 'SPRINKLER')",
                id, area, cropId, soilId, start, end);
        return id;
    }

    private void insertBalance(UUID planId, String date, int revision, boolean current) {
        db.update("INSERT INTO daily_water_balance (area_id, balance_date, crop_id, soil_profile_id, "
                        + "management_plan_id, cycle_day, min_irrigation_interval_days, etp_mm, precipitation_mm, "
                        + "manual_irrigation_mm, field_capacity_pct, wilting_point_pct, bulk_density_g_cm3, "
                        + "root_depth_mm, kc, f_factor, sprinkler_rate_mm_h, etc_mm, cad_mm, afd_initial_mm, "
                        + "afd_final_mm, water_deficit_mm, irrigation_recommended, operating_time_hours, "
                        + "methodology_id, methodology_version, revision, is_current) "
                        + "VALUES (?, ?::date, ?, ?, ?, 1, 4, 4, 0, 0, 30, 15, 1.2, 400, 0.8, 0.5, 6, 3.2, 72, 36, "
                        + "32.8, 3.2, false, 0, 'WATER_BALANCE_AFD', '4.0', ?, ?)",
                areaId, date, cropId, soilId, planId, revision, current);
    }

    private Map<String, Object> plan(UUID id) {
        return db.queryForMap("SELECT end_date, active FROM management_plans WHERE id = ?", id);
    }

    @Test
    void openPlansReceiveTheLastCurrentBalanceDateOrTheStartDateAndAllPlansBecomeInactive() {
        migrateTo("11");
        insertCatalog();
        UUID closed = insertPlan(areaId, "2026-01-01", "2026-01-31");
        UUID openWithBalances = insertPlan(areaId, "2026-02-01", null);
        UUID openWithoutBalances = insertPlan(otherAreaId, "2026-03-10", null);
        insertBalance(closed, "2026-01-05", 1, true);
        insertBalance(openWithBalances, "2026-02-01", 1, true);
        insertBalance(openWithBalances, "2026-02-02", 1, true);
        // revisão antiga (não corrente) de uma data posterior não conta
        insertBalance(openWithBalances, "2026-02-03", 1, false);
        long balancesBefore = db.queryForObject("SELECT count(*) FROM daily_water_balance", Long.class);
        var balanceRowsBefore = db.queryForList("SELECT * FROM daily_water_balance ORDER BY balance_date, revision");

        migrateTo("12");

        assertThat(plan(closed).get("end_date")).isEqualTo(java.sql.Date.valueOf(LocalDate.of(2026, 1, 31)));
        assertThat(plan(openWithBalances).get("end_date")).isEqualTo(java.sql.Date.valueOf(LocalDate.of(2026, 2, 2)));
        assertThat(plan(openWithoutBalances).get("end_date"))
                .isEqualTo(java.sql.Date.valueOf(LocalDate.of(2026, 3, 10)));
        assertThat(db.queryForObject("SELECT count(*) FROM management_plans WHERE active", Long.class)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM daily_water_balance", Long.class)).isEqualTo(balancesBefore);
        assertThat(db.queryForList("SELECT * FROM daily_water_balance ORDER BY balance_date, revision"))
                .isEqualTo(balanceRowsBefore);
    }

    @Test
    void endDateIsNotNullAndActiveHasNoDefault() {
        migrateTo("12");
        insertCatalog();

        assertThatThrownBy(() -> insertPlanWithActive(areaId, "2026-01-01", null, false))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> db.update("INSERT INTO management_plans (area_id, crop_id, soil_profile_id, "
                        + "start_date, end_date, f_factor, sprinkler_rate_mm_h, min_irrigation_interval_days, "
                        + "irrigation_system) VALUES (?, ?, ?, '2026-01-01', '2026-01-31', 0.5, 6, 4, 'SPRINKLER')",
                areaId, cropId, soilId))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertPlanWithActive(areaId, "2026-01-10", "2026-01-09", false))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_management_plans_dates");
    }

    @Test
    void partialIndexAllowsOneActivePlanPerAreaAndOverlappingPeriods() {
        migrateTo("12");
        insertCatalog();

        insertPlanWithActive(areaId, "2026-01-01", "2026-06-30", true);
        // períodos sobrepostos são aceitos quando o outro plano está inativo
        assertThatCode(() -> insertPlanWithActive(areaId, "2026-03-01", "2026-04-30", false))
                .doesNotThrowAnyException();
        assertThatCode(() -> insertPlanWithActive(areaId, "2026-03-01", "2026-04-30", false))
                .doesNotThrowAnyException();
        // outra área tem o seu próprio plano ativo
        assertThatCode(() -> insertPlanWithActive(otherAreaId, "2026-01-01", "2026-06-30", true))
                .doesNotThrowAnyException();
        // segundo ativo na mesma área: recusado pelo índice
        assertThatThrownBy(() -> insertPlanWithActive(areaId, "2027-01-01", "2027-06-30", true))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_management_plan_one_active_per_area");
    }

    private void insertPlanWithActive(UUID area, String start, String end, boolean active) {
        db.update("INSERT INTO management_plans (area_id, crop_id, soil_profile_id, start_date, end_date, f_factor, "
                        + "sprinkler_rate_mm_h, min_irrigation_interval_days, irrigation_system, active) "
                        + "VALUES (?, ?, ?, ?::date, ?::date, 0.5, 6, 4, 'SPRINKLER', ?)",
                area, cropId, soilId, start, end, active);
    }
}
