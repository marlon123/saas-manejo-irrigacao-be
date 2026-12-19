package com.irrigation.infrastructure.persistence;

import com.irrigation.support.PostgresIntegrationTest;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Migração V9 para V10 (sistema de irrigação no plano) sobre dados da V9: todo plano existente fica com
 * {@code SPRINKLER}, a coluna é obrigatória e sem DEFAULT, a CHECK recusa outros valores, nada é copiado de
 * {@code areas.irrigation_system_type} e nenhum balanço gravado é alterado ou recriado.
 *
 * <p>Cada teste usa um banco próprio no mesmo container: migra até a V9, insere dados e migra até a V10.
 */
class ManagementPlanIrrigationSystemMigrationIntegrationTest extends PostgresIntegrationTest {

    private static final String CHECK = "chk_management_plans_irrigation_system";

    private String url;
    private JdbcTemplate db;

    private final UUID soilId = UUID.randomUUID();
    private final UUID cropId = UUID.randomUUID();
    private final UUID pivotAreaId = UUID.randomUUID();
    private final UUID sprinklerAreaId = UUID.randomUUID();
    private final UUID noSystemAreaId = UUID.randomUUID();
    private final UUID pivotAreaPlanId = UUID.randomUUID();
    private final UUID sprinklerAreaPlanId = UUID.randomUUID();
    private final UUID noSystemAreaPlanId = UUID.randomUUID();

    @BeforeEach
    void createIsolatedDatabase() {
        String name = "v10_" + UUID.randomUUID().toString().replace("-", "");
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

    /** Dados no formato da V9: três áreas (CENTER_PIVOT, SPRINKLER e sem sistema), um plano em cada uma. */
    private void insertV9Data() {
        db.update("INSERT INTO soil_profiles (id, soil_type, bulk_density) VALUES (?, 'Argiloso', 1.300)", soilId);
        db.update("INSERT INTO crops (id, name) VALUES (?, 'Milho')", cropId);
        db.update("INSERT INTO areas (id, name, irrigation_system_type) VALUES (?, 'Pivô', 'CENTER_PIVOT')",
                pivotAreaId);
        db.update("INSERT INTO areas (id, name, irrigation_system_type) VALUES (?, 'Aspersão', 'SPRINKLER')",
                sprinklerAreaId);
        db.update("INSERT INTO areas (id, name) VALUES (?, 'Sem sistema')", noSystemAreaId);
        insertPlan(pivotAreaPlanId, pivotAreaId);
        insertPlan(sprinklerAreaPlanId, sprinklerAreaId);
        insertPlan(noSystemAreaPlanId, noSystemAreaId);
        insertBalance("2026-01-01", 1, false, true);
        insertBalance("2026-01-01", 2, true, true);
        insertBalance("2026-01-02", 1, true, false);
    }

    private void insertPlan(UUID id, UUID areaId) {
        db.update("INSERT INTO management_plans (id, area_id, crop_id, soil_profile_id, start_date, "
                + "f_factor, sprinkler_rate_mm_h, min_irrigation_interval_days) "
                + "VALUES (?, ?, ?, ?, '2026-01-01', 0.5000, 6.0000, 4)", id, areaId, cropId, soilId);
    }

    /** Balanço no formato da V9 (nomes da V8), legado (cycle_day_tr) ou derivado (cycle_day). */
    private void insertBalance(String date, int revision, boolean current, boolean legacy) {
        db.update("INSERT INTO daily_water_balance (id, area_id, balance_date, crop_id, soil_profile_id, "
                + "management_plan_id, cycle_day_tr, cycle_day, min_irrigation_interval_days, "
                + "etp_mm, precipitation_mm, manual_irrigation_mm, field_capacity_pct, wilting_point_pct, "
                + "bulk_density_g_cm3, root_depth_mm, kc, f_factor, sprinkler_rate_mm_h, etc_mm, cad_mm, "
                + "afd_initial_mm, afd_final_mm, water_deficit_mm, applied_depth, irrigation_recommended, "
                + "operating_time_hours, methodology_id, methodology_version, revision, is_current) "
                + "VALUES (?, ?, ?::date, ?, ?, ?, ?, ?, ?, 5.000, 0.000, 1.500, 30.00, 15.00, 1.200, 400.00, "
                + "0.80, 0.5000, 6.0000, 4, 72, 36, 32, 4, 5.5, true, 0.6666666667, 'water-balance', '3.0', "
                + "?, ?)",
                UUID.randomUUID(), pivotAreaId, date, cropId, soilId, pivotAreaPlanId,
                legacy ? 3 : null, legacy ? null : 5, legacy ? null : 4, revision, current);
    }

    private List<Map<String, Object>> balanceRows() {
        return db.queryForList("SELECT * FROM daily_water_balance ORDER BY balance_date, revision");
    }

    private void assertViolation(Runnable statement, String text) {
        assertThatThrownBy(statement::run).isInstanceOf(DataAccessException.class).hasMessageContaining(text);
    }

    private Map<String, Object> irrigationSystemColumn() {
        return db.queryForMap("SELECT is_nullable, column_default, data_type FROM information_schema.columns "
                + "WHERE table_name = 'management_plans' AND column_name = 'irrigation_system'");
    }

    @Test
    void columnIsNotNullWithoutDefaultAndExistingPlansReceiveSprinkler() {
        migrateTo("9");
        insertV9Data();
        assertThat(db.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_name = "
                + "'management_plans' AND column_name = 'irrigation_system'", Integer.class)).isZero();
        Map<UUID, Map<String, Object>> before = plansById();

        migrateTo("10");

        Map<String, Object> column = irrigationSystemColumn();
        assertThat(column.get("is_nullable")).isEqualTo("NO");
        assertThat(column.get("column_default")).as("sem DEFAULT").isNull();
        assertThat(db.queryForList("SELECT irrigation_system FROM management_plans", String.class))
                .hasSize(3).containsOnly("SPRINKLER");

        Map<UUID, Map<String, Object>> after = plansById();
        assertThat(after.keySet()).isEqualTo(before.keySet());
        after.forEach((id, row) -> {
            row.remove("irrigation_system");
            assertThat(row).as("colunas antigas do plano %s", id).isEqualTo(before.get(id));
        });
    }

    private Map<UUID, Map<String, Object>> plansById() {
        Map<UUID, Map<String, Object>> result = new java.util.LinkedHashMap<>();
        for (Map<String, Object> row : db.queryForList("SELECT * FROM management_plans ORDER BY id")) {
            result.put((UUID) row.get("id"), new java.util.LinkedHashMap<>(row));
        }
        return result;
    }

    @Test
    void v10DoesNotCopyTheAreaIrrigationSystemToThePlan() {
        migrateTo("9");
        insertV9Data();
        migrateTo("10");

        Map<String, Object> pivot = db.queryForMap("SELECT a.irrigation_system_type AS area_system, "
                + "p.irrigation_system AS plan_system FROM management_plans p JOIN areas a ON a.id = p.area_id "
                + "WHERE p.id = ?", pivotAreaPlanId);
        assertThat(pivot.get("area_system")).isEqualTo("CENTER_PIVOT");
        assertThat(pivot.get("plan_system")).isEqualTo("SPRINKLER");

        // a área não é alterada pela migração
        assertThat(db.queryForObject("SELECT irrigation_system_type FROM areas WHERE id = ?", String.class,
                pivotAreaId)).isEqualTo("CENTER_PIVOT");
        assertThat(db.queryForObject("SELECT irrigation_system_type FROM areas WHERE id = ?", String.class,
                sprinklerAreaId)).isEqualTo("SPRINKLER");
        assertThat(db.queryForObject("SELECT irrigation_system_type FROM areas WHERE id = ?", String.class,
                noSystemAreaId)).isNull();
    }

    @Test
    void checkAcceptsOnlySprinklerAndCenterPivot() {
        migrateTo("9");
        insertV9Data();
        migrateTo("10");
        String insert = "INSERT INTO management_plans (area_id, crop_id, soil_profile_id, start_date, end_date, "
                + "f_factor, sprinkler_rate_mm_h, min_irrigation_interval_days, irrigation_system) "
                + "VALUES (?, ?, ?, ?::date, ?::date, 0.5, 10, 1, ?)";

        db.update(insert, pivotAreaId, cropId, soilId, "2025-01-01", "2025-01-31", "SPRINKLER");
        db.update(insert, pivotAreaId, cropId, soilId, "2025-02-01", "2025-02-28", "CENTER_PIVOT");
        for (String invalid : new String[]{"DRIP", "sprinkler", "center_pivot", "", "SPRINKLER "}) {
            assertViolation(() -> db.update(insert, pivotAreaId, cropId, soilId, "2025-03-01", "2025-03-31",
                    invalid), CHECK);
        }
        assertViolation(() -> db.update("UPDATE management_plans SET irrigation_system = 'DRIP' WHERE id = ?",
                pivotAreaPlanId), CHECK);
        assertThat(db.update("UPDATE management_plans SET irrigation_system = 'CENTER_PIVOT' WHERE id = ?",
                pivotAreaPlanId)).isEqualTo(1);
    }

    @Test
    void insertWithoutTheValueOrWithNullIsRejectedBecauseThereIsNoDefault() {
        migrateTo("9");
        insertV9Data();
        migrateTo("10");

        assertViolation(() -> db.update("INSERT INTO management_plans (area_id, crop_id, soil_profile_id, "
                + "start_date, f_factor, sprinkler_rate_mm_h, min_irrigation_interval_days) "
                + "VALUES (?, ?, ?, '2025-01-01', 0.5, 10, 1)", pivotAreaId, cropId, soilId),
                "irrigation_system");
        assertViolation(() -> db.update("INSERT INTO management_plans (area_id, crop_id, soil_profile_id, "
                + "start_date, f_factor, sprinkler_rate_mm_h, min_irrigation_interval_days, irrigation_system) "
                + "VALUES (?, ?, ?, '2025-01-01', 0.5, 10, 1, NULL)", pivotAreaId, cropId, soilId),
                "irrigation_system");
    }

    @Test
    void noBalanceIsChangedOrRecreated() {
        migrateTo("9");
        insertV9Data();
        List<Map<String, Object>> before = balanceRows();
        assertThat(before).hasSize(3);
        Integer oid = db.queryForObject("SELECT 'daily_water_balance'::regclass::oid::int", Integer.class);
        List<String> triggers = db.queryForList(
                "SELECT tgname FROM pg_trigger WHERE tgrelid = 'daily_water_balance'::regclass AND NOT tgisinternal "
                        + "ORDER BY tgname", String.class);

        migrateTo("10");

        List<Map<String, Object>> after = balanceRows();
        assertThat(after).as("contagem e todas as colunas, inclusive revision e is_current").isEqualTo(before);
        assertThat(after).extracting(row -> row.get("revision")).containsExactly(1, 2, 1);
        assertThat(after).extracting(row -> row.get("is_current")).containsExactly(false, true, true);
        assertThat(db.queryForObject("SELECT 'daily_water_balance'::regclass::oid::int", Integer.class))
                .as("a tabela não foi recriada").isEqualTo(oid);
        assertThat(db.queryForList("SELECT tgname FROM pg_trigger WHERE tgrelid = "
                + "'daily_water_balance'::regclass AND NOT tgisinternal ORDER BY tgname", String.class))
                .isEqualTo(triggers);
        assertThat(db.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_name = "
                + "'daily_water_balance' AND column_name = 'irrigation_system'", Integer.class)).isZero();
    }

    @Test
    void historyIsOneToTenAndChecksumsOfV1ToV9AreUnchanged() {
        migrateTo("9");
        List<Map<String, Object>> before = db.queryForList("SELECT version, checksum FROM flyway_schema_history "
                + "WHERE version IS NOT NULL ORDER BY installed_rank");
        assertThat(before).hasSize(9);

        migrateTo("10");

        List<Map<String, Object>> history = db.queryForList("SELECT version, checksum, success "
                + "FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank");
        assertThat(history).extracting(row -> row.get("version"))
                .containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10");
        assertThat(history).allSatisfy(row -> assertThat(row.get("success")).isEqualTo(true));
        assertThat(history.subList(0, 9)).extracting(row -> row.get("checksum"))
                .containsExactlyElementsOf(before.stream().map(row -> row.get("checksum")).toList());
    }
}
