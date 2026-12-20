package com.irrigation.infrastructure.persistence;

import com.irrigation.support.PostgresIntegrationTest;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Migração V10 para V11 (tempo de irrigação do pivô central e sistema de irrigação no balanço) sobre balanços
 * gravados nas versões "1.0", "2.0" e "3.0": as cinco colunas novas ficam nulas, nenhuma revisão é criada e o
 * tempo de funcionamento permanece como gravado. Depois da V11, valida inserts válidos, as CHECKs e a
 * imutabilidade das colunas novas (trigger da V6).
 *
 * <p>Cada teste usa um banco próprio no mesmo container: migra até a V10, insere dados e migra até a V11.
 */
class PivotTimingMigrationIntegrationTest extends PostgresIntegrationTest {

    private static final String IMMUTABLE = "immutable_daily_water_balance";
    private static final String OPERATING_TIME = "0.6666666667";

    private String url;
    private JdbcTemplate db;
    private int dayCounter;

    private final UUID soilId = UUID.randomUUID();
    private final UUID cropId = UUID.randomUUID();
    private final UUID areaId = UUID.randomUUID();
    private final UUID planId = UUID.randomUUID();

    @BeforeEach
    void createIsolatedDatabase() {
        String name = "v11_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE DATABASE " + name);
        url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + name);
        db = new JdbcTemplate(new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()));
        dayCounter = 0;
    }

    private void migrateTo(String target) {
        Flyway.configure()
                .dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target(target)
                .load()
                .migrate();
    }

    private void insertParents() {
        db.update("INSERT INTO soil_profiles (id, soil_type, bulk_density) VALUES (?, 'Argiloso', 1.300)", soilId);
        db.update("INSERT INTO crops (id, name) VALUES (?, 'Milho')", cropId);
        db.update("INSERT INTO areas (id, name) VALUES (?, 'Pivô')", areaId);
        db.update("INSERT INTO management_plans (id, area_id, crop_id, soil_profile_id, start_date, "
                + "f_factor, sprinkler_rate_mm_h, min_irrigation_interval_days, irrigation_system) "
                + "VALUES (?, ?, ?, ?, '2026-01-01', 0.5000, 6.0000, 4, 'CENTER_PIVOT')",
                planId, areaId, cropId, soilId);
    }

    /** Balanços no formato da V10 (sem as colunas da V11): versão "1.0" legada, "2.0" e "3.0" derivadas. */
    private void insertV10Balances() {
        insertOldBalance("2026-01-01", "1.0", true);
        insertOldBalance("2026-01-02", "2.0", false);
        insertOldBalance("2026-01-03", "3.0", false);
    }

    private void insertOldBalance(String date, String version, boolean legacy) {
        db.update("INSERT INTO daily_water_balance (id, area_id, balance_date, crop_id, soil_profile_id, "
                + "management_plan_id, cycle_day_tr, cycle_day, min_irrigation_interval_days, "
                + "etp_mm, precipitation_mm, manual_irrigation_mm, field_capacity_pct, wilting_point_pct, "
                + "bulk_density_g_cm3, root_depth_mm, kc, f_factor, sprinkler_rate_mm_h, etc_mm, cad_mm, "
                + "afd_initial_mm, afd_final_mm, water_deficit_mm, applied_depth, irrigation_recommended, "
                + "operating_time_hours, methodology_id, methodology_version, revision, is_current) "
                + "VALUES (?, ?, ?::date, ?, ?, ?, ?, ?, ?, 5.000, 0.000, 1.500, 30.00, 15.00, 1.200, 400.00, "
                + "0.80, 0.5000, 6.0000, 4, 72, 36, 32, 4, 5.5, true, " + OPERATING_TIME
                + ", 'water-balance', ?, 1, true)",
                UUID.randomUUID(), areaId, date, cropId, soilId, planId,
                legacy ? 3 : null, legacy ? null : 5, legacy ? null : 4, version);
    }

    /** Insere um balanço no formato da V11; cada chamada usa uma data nova. */
    private void insertBalance(boolean recommended, String system, String status, Integer speed,
                               String depth, String lap, String operatingTime) {
        LocalDate date = LocalDate.of(2027, 1, 1).plusDays(++dayCounter);
        db.update("INSERT INTO daily_water_balance (id, area_id, balance_date, crop_id, soil_profile_id, "
                + "management_plan_id, cycle_day, min_irrigation_interval_days, "
                + "etp_mm, precipitation_mm, manual_irrigation_mm, field_capacity_pct, wilting_point_pct, "
                + "bulk_density_g_cm3, root_depth_mm, kc, f_factor, sprinkler_rate_mm_h, etc_mm, cad_mm, "
                + "afd_initial_mm, afd_final_mm, water_deficit_mm, applied_depth, irrigation_recommended, "
                + "operating_time_hours, methodology_id, methodology_version, revision, is_current, "
                + "irrigation_system, pivot_timing_status, pivot_speed_percent, pivot_depth_mm, "
                + "pivot_lap_time_hours) "
                + "VALUES (?, ?, ?, ?, ?, ?, 5, 4, 5.000, 0.000, 0.000, 30.00, 15.00, 1.200, 400.00, "
                + "0.80, 0.5000, 6.0000, 4, 72, 36, 32, 4, 5.5, ?, ?::numeric, 'water-balance', '4.0', 1, true, "
                + "?, ?, ?, ?::numeric, ?::numeric)",
                UUID.randomUUID(), areaId, date, cropId, soilId, planId, recommended, operatingTime,
                system, status, speed, depth, lap);
    }

    private UUID insertConfigurationFoundRow() {
        insertBalance(true, "CENTER_PIVOT", "CONFIGURATION_FOUND", 50, "10.0", "20.00", "20.00");
        return db.queryForObject("SELECT id FROM daily_water_balance WHERE pivot_timing_status IS NOT NULL",
                UUID.class);
    }

    private void assertViolation(Runnable statement, String text) {
        assertThatThrownBy(statement::run).isInstanceOf(DataAccessException.class).hasMessageContaining(text);
    }

    private static final List<String> NEW_COLUMNS = List.of("pivot_timing_status", "pivot_speed_percent",
            "pivot_depth_mm", "pivot_lap_time_hours", "irrigation_system");

    @Test
    void v11LeavesExistingBalancesUntouchedWithFiveNullColumns() {
        migrateTo("10");
        insertParents();
        insertV10Balances();
        for (String column : NEW_COLUMNS) {
            assertThat(db.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_name = "
                    + "'daily_water_balance' AND column_name = ?", Integer.class, column)).isZero();
        }
        List<Map<String, Object>> before = db.queryForList(
                "SELECT * FROM daily_water_balance ORDER BY balance_date, revision");
        Integer oid = db.queryForObject("SELECT 'daily_water_balance'::regclass::oid::int", Integer.class);

        migrateTo("11");

        List<Map<String, Object>> after = db.queryForList(
                "SELECT * FROM daily_water_balance ORDER BY balance_date, revision");
        assertThat(after).hasSize(3);
        assertThat(db.queryForObject("SELECT 'daily_water_balance'::regclass::oid::int", Integer.class))
                .as("a tabela não foi recriada").isEqualTo(oid);
        assertThat(after).extracting(row -> row.get("methodology_version")).containsExactly("1.0", "2.0", "3.0");
        assertThat(after).extracting(row -> row.get("revision")).containsOnly(1);
        assertThat(after).extracting(row -> row.get("is_current")).containsOnly(true);
        for (int i = 0; i < after.size(); i++) {
            Map<String, Object> row = after.get(i);
            for (String column : NEW_COLUMNS) {
                assertThat(row).as("coluna %s existe", column).containsKey(column);
                assertThat(row.get(column)).as("%s nula na versão %s", column, row.get("methodology_version"))
                        .isNull();
            }
            Map<String, Object> old = new java.util.LinkedHashMap<>(row);
            NEW_COLUMNS.forEach(old::remove);
            assertThat(old).as("colunas antigas inalteradas").isEqualTo(before.get(i));
            assertThat((BigDecimal) row.get("operating_time_hours")).isEqualByComparingTo(OPERATING_TIME);
        }
    }

    @Test
    void validInsertsAreAccepted() {
        migrateTo("11");
        insertParents();
        insertBalance(true, "SPRINKLER", null, null, null, null, "0.5");
        insertBalance(false, "CENTER_PIVOT", null, null, null, null, "0");
        insertBalance(true, "CENTER_PIVOT", "CONFIGURATION_FOUND", 50, "10.0", "20.00", "20.00");
        insertBalance(true, "CENTER_PIVOT", "REIRRIGATION_REQUIRED", 10, "22.0", "74.40", "74.40");
        assertThat(db.queryForObject("SELECT count(*) FROM daily_water_balance", Integer.class)).isEqualTo(4);
        Map<String, Object> reirrigation = db.queryForMap("SELECT * FROM daily_water_balance "
                + "WHERE pivot_timing_status = 'REIRRIGATION_REQUIRED'");
        assertThat(reirrigation.get("pivot_speed_percent")).isEqualTo(10);
        assertThat((BigDecimal) reirrigation.get("pivot_depth_mm")).isEqualByComparingTo("22.0");
        assertThat((BigDecimal) reirrigation.get("pivot_lap_time_hours")).isEqualByComparingTo("74.40");
        assertThat(reirrigation.get("irrigation_system")).isEqualTo("CENTER_PIVOT");
    }

    @Test
    void invalidStatusIsRejected() {
        migrateTo("11");
        insertParents();
        for (String invalid : new String[]{"OTHER", "configuration_found", ""}) {
            assertViolation(() -> insertBalance(true, "CENTER_PIVOT", invalid, 50, "10.0", "20.00", "20.00"),
                    "chk_daily_water_balance_pivot_status");
        }
    }

    @Test
    void partiallyFilledPivotColumnsAreRejected() {
        migrateTo("11");
        insertParents();
        String allOrNone = "chk_daily_water_balance_pivot_all_or_none";
        assertViolation(() -> insertBalance(true, "CENTER_PIVOT", "CONFIGURATION_FOUND", null, "10.0", "20.00",
                "20.00"), allOrNone);
        assertViolation(() -> insertBalance(true, "CENTER_PIVOT", "CONFIGURATION_FOUND", 50, null, "20.00",
                "20.00"), allOrNone);
        assertViolation(() -> insertBalance(true, "CENTER_PIVOT", "CONFIGURATION_FOUND", 50, "10.0", null,
                "20.00"), allOrNone);
        assertViolation(() -> insertBalance(true, "CENTER_PIVOT", null, 50, "10.0", "20.00", "20.00"), allOrNone);
        assertViolation(() -> insertBalance(true, "CENTER_PIVOT", null, 50, null, null, "20.00"), allOrNone);
        assertViolation(() -> insertBalance(true, "CENTER_PIVOT", null, null, "10.0", null, "20.00"), allOrNone);
        assertViolation(() -> insertBalance(true, "CENTER_PIVOT", null, null, null, "20.00", "20.00"), allOrNone);
    }

    @Test
    void reirrigationRequiredWithValuesOtherThanTheMaximumConfigurationIsRejected() {
        migrateTo("11");
        insertParents();
        String check = "chk_daily_water_balance_pivot_reirrigation";
        assertViolation(() -> insertBalance(true, "CENTER_PIVOT", "REIRRIGATION_REQUIRED", 11, "22.0", "74.40",
                "74.40"), check);
        assertViolation(() -> insertBalance(true, "CENTER_PIVOT", "REIRRIGATION_REQUIRED", 10, "21.0", "74.40",
                "74.40"), check);
        assertViolation(() -> insertBalance(true, "CENTER_PIVOT", "REIRRIGATION_REQUIRED", 10, "22.0", "74.00",
                "74.00"), check);
    }

    @Test
    void pivotResultOnNonRecommendedDayIsRejected() {
        migrateTo("11");
        insertParents();
        assertViolation(() -> insertBalance(false, "CENTER_PIVOT", "CONFIGURATION_FOUND", 50, "10.0", "20.00",
                "20.00"), "chk_daily_water_balance_pivot_values");
    }

    @Test
    void operatingTimeDifferentFromLapTimeIsRejected() {
        migrateTo("11");
        insertParents();
        assertViolation(() -> insertBalance(true, "CENTER_PIVOT", "CONFIGURATION_FOUND", 50, "10.0", "20.00",
                "19.00"), "chk_daily_water_balance_pivot_operating_time");
    }

    @Test
    void irrigationSystemOutsideSprinklerAndCenterPivotIsRejected() {
        migrateTo("11");
        insertParents();
        for (String invalid : new String[]{"DRIP", "sprinkler", "center_pivot", "", "SPRINKLER "}) {
            assertViolation(() -> insertBalance(true, invalid, null, null, null, null, "0.5"),
                    "chk_daily_water_balance_irrigation_system");
        }
    }

    @Test
    void pivotResultWithNullOrSprinklerSystemIsRejected() {
        migrateTo("11");
        insertParents();
        String check = "chk_daily_water_balance_pivot_system";
        assertViolation(() -> insertBalance(true, "SPRINKLER", "CONFIGURATION_FOUND", 50, "10.0", "20.00",
                "20.00"), check);
        assertViolation(() -> insertBalance(true, null, "CONFIGURATION_FOUND", 50, "10.0", "20.00", "20.00"),
                check);
    }

    @Test
    void updateOfEachPivotColumnAndOfIrrigationSystemIsRejectedByTheImmutabilityTrigger() {
        migrateTo("11");
        insertParents();
        UUID id = insertConfigurationFoundRow();
        String[] updates = {
                "pivot_timing_status = 'REIRRIGATION_REQUIRED'",
                "pivot_speed_percent = 60",
                "pivot_depth_mm = 12.0",
                "pivot_lap_time_hours = 30.00",
                "irrigation_system = 'SPRINKLER'",
                "pivot_timing_status = NULL, pivot_speed_percent = NULL, pivot_depth_mm = NULL, "
                        + "pivot_lap_time_hours = NULL, irrigation_system = NULL"};
        for (String set : updates) {
            assertViolation(() -> db.update("UPDATE daily_water_balance SET " + set + " WHERE id = ?", id),
                    IMMUTABLE);
        }
        // balanço legado: preencher as colunas novas também é recusado
        migrateTo("11");
        insertBalance(true, null, null, null, null, null, "0.5");
        UUID legacyLike = db.queryForObject("SELECT id FROM daily_water_balance WHERE irrigation_system IS NULL",
                UUID.class);
        assertViolation(() -> db.update("UPDATE daily_water_balance SET irrigation_system = 'CENTER_PIVOT' "
                + "WHERE id = ?", legacyLike), IMMUTABLE);
        assertThat(db.queryForObject("SELECT irrigation_system FROM daily_water_balance WHERE id = ?",
                String.class, id)).isEqualTo("CENTER_PIVOT");
    }

    @Test
    void historyIsOneToElevenAndChecksumsOfV1ToV10AreUnchanged() {
        migrateTo("10");
        List<Map<String, Object>> before = db.queryForList("SELECT version, checksum FROM flyway_schema_history "
                + "WHERE version IS NOT NULL ORDER BY installed_rank");
        assertThat(before).hasSize(10);
        migrateTo("11");
        List<Map<String, Object>> history = db.queryForList("SELECT version, checksum, success "
                + "FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank");
        assertThat(history).extracting(row -> row.get("version"))
                .containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11");
        assertThat(history).allSatisfy(row -> assertThat(row.get("success")).isEqualTo(true));
        assertThat(history.subList(0, 10)).extracting(row -> row.get("checksum"))
                .containsExactlyElementsOf(before.stream().map(row -> row.get("checksum")).toList());
    }
}
