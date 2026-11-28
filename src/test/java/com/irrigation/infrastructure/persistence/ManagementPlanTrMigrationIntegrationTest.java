package com.irrigation.infrastructure.persistence;

import com.irrigation.support.PostgresIntegrationTest;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Migração V6 para V7 (intervalo mínimo de rega, TR) sobre dados da V6: plano com TR = 1, balanço legado
 * intacto (inclusive revisão não corrente), CHECKs, índice parcial, imutabilidade preservada e atomicidade.
 *
 * <p>Cada teste usa um banco próprio no mesmo container: migra até a V6, insere dados e migra até a V7.
 */
class ManagementPlanTrMigrationIntegrationTest extends PostgresIntegrationTest {

    private static final String IMMUTABLE = "immutable_daily_water_balance";
    private static final Set<String> NEW_BALANCE_COLUMNS =
            Set.of("cycle_day", "min_irrigation_interval_days", "days_since_reference");

    private String url;
    private JdbcTemplate db;

    private final UUID areaId = UUID.randomUUID();
    private final UUID soilId = UUID.randomUUID();
    private final UUID cropId = UUID.randomUUID();
    private final UUID planId = UUID.randomUUID();

    @BeforeEach
    void createIsolatedDatabase() {
        String name = "v7_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE DATABASE " + name);
        url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + name);
        db = new JdbcTemplate(new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()));
    }

    private Flyway flyway(String target, String... locations) {
        return Flyway.configure()
                .dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations(locations.length == 0 ? new String[]{"classpath:db/migration"} : locations)
                .target(target)
                .load();
    }

    private void migrateTo(String target) {
        flyway(target).migrate();
    }

    /** Dados no formato da V6: cadastros, um plano (sem TR), meteorologia e IM. */
    private void insertV6Data() {
        db.update("INSERT INTO areas (id, name) VALUES (?, 'Talhão')", areaId);
        db.update("INSERT INTO soil_profiles (id, soil_type, bulk_density) VALUES (?, 'Argiloso', 1.300)", soilId);
        db.update("INSERT INTO crops (id, name) VALUES (?, 'Milho')", cropId);
        db.update("INSERT INTO management_plans (id, area_id, crop_id, soil_profile_id, start_date, "
                + "f_factor, sprinkler_rate_mm_h) VALUES (?, ?, ?, ?, '2026-01-01', 0.5000, 6.0000)",
                planId, areaId, cropId, soilId);
        db.update("INSERT INTO daily_weather (area_id, weather_date, etp_mm, precipitation_mm) "
                + "VALUES (?, '2026-01-01', 5.250, 0)", areaId);
        db.update("INSERT INTO applied_irrigation (area_id, irrigation_date, applied_irrigation_mm) "
                + "VALUES (?, '2026-01-01', 2.750)", areaId);
    }

    /** Balanço no formato da V6 (cycle_day_tr preenchido), com valores fixos. */
    private UUID insertLegacyBalance(String date, int revision, boolean current) {
        UUID id = UUID.randomUUID();
        db.update("INSERT INTO daily_water_balance (id, area_id, balance_date, crop_id, soil_profile_id, "
                + "management_plan_id, cycle_day_tr, etp_mm, precipitation_mm, applied_irrigation_mm, "
                + "field_capacity_pct, wilting_point_pct, bulk_density_g_cm3, root_depth_mm, kc, f_factor, "
                + "sprinkler_rate_mm_h, etc_mm, cad_mm, afd_initial_mm, afd_final_mm, ideal_irrigation_mm, "
                + "irrigation_recommended, operating_time_hours, methodology_id, methodology_version, "
                + "revision, is_current) VALUES (?, ?, ?::date, ?, ?, ?, 3, 5.000, 0.000, 2.750, 30.00, 15.00, "
                + "1.200, 400.00, 0.80, 0.5000, 6.0000, 4, 72, 36, 32, 4, true, 0.6666666667, 'water-balance', "
                + "'1.0', ?, ?)",
                id, areaId, date, cropId, soilId, planId, revision, current);
        return id;
    }

    /**
     * Balanço no formato da V7. Os três valores do contexto do ciclo e o legado são parâmetros, porque
     * são o que os CHECKs avaliam. {@code recommended} controla o predicado do índice parcial.
     */
    private UUID insertDerivedBalance(String date, int revision, boolean current, Integer cycleDayTr,
                                      Integer cycleDay, Integer interval, Integer daysSince,
                                      boolean recommended) {
        UUID id = UUID.randomUUID();
        db.update("INSERT INTO daily_water_balance (id, area_id, balance_date, crop_id, soil_profile_id, "
                + "management_plan_id, cycle_day_tr, cycle_day, min_irrigation_interval_days, "
                + "days_since_reference, etp_mm, precipitation_mm, applied_irrigation_mm, "
                + "field_capacity_pct, wilting_point_pct, bulk_density_g_cm3, root_depth_mm, kc, f_factor, "
                + "sprinkler_rate_mm_h, etc_mm, cad_mm, afd_initial_mm, afd_final_mm, ideal_irrigation_mm, "
                + "irrigation_recommended, operating_time_hours, methodology_id, methodology_version, "
                + "revision, is_current) VALUES (?, ?, ?::date, ?, ?, ?, ?, ?, ?, ?, 5.000, 0.000, 0.000, "
                + "30.00, 15.00, 1.200, 400.00, 0.80, 0.5000, 6.0000, 4, 72, 36, 32, 4, ?, 0, 'water-balance', "
                + "'2.0', ?, ?)",
                id, areaId, date, cropId, soilId, planId, cycleDayTr, cycleDay, interval, daysSince,
                recommended, revision, current);
        return id;
    }

    private List<Map<String, Object>> balanceRows() {
        return db.queryForList("SELECT * FROM daily_water_balance ORDER BY balance_date, revision");
    }

    private static Map<String, Object> withoutNewColumns(Map<String, Object> row) {
        Map<String, Object> copy = new LinkedHashMap<>(row);
        copy.keySet().removeAll(NEW_BALANCE_COLUMNS);
        return copy;
    }

    private void assertViolation(Runnable statement, String name) {
        assertThatThrownBy(statement::run)
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining(name);
    }

    private void prepareV7() {
        migrateTo("6");
        insertV6Data();
        migrateTo("7");
    }

    // ------------------------------------------------------------------------------------
    // Migração sobre dados da V6
    // ------------------------------------------------------------------------------------

    @Test
    void migrationGivesExistingPlansTrOneAndKeepsEveryOtherColumn() {
        migrateTo("6");
        insertV6Data();
        Map<String, Object> before = db.queryForMap("SELECT * FROM management_plans WHERE id = ?", planId);

        migrateTo("7");

        Map<String, Object> after = db.queryForMap("SELECT * FROM management_plans WHERE id = ?", planId);
        assertThat(after.get("min_irrigation_interval_days")).isEqualTo(1);
        Map<String, Object> afterWithoutNew = new LinkedHashMap<>(after);
        afterWithoutNew.remove("min_irrigation_interval_days");
        assertThat(afterWithoutNew).as("colunas antigas do plano, inclusive created_at e updated_at")
                .isEqualTo(before);
    }

    @Test
    void migrationKeepsLegacyBalancesIntactIncludingTheNonCurrentRevision() {
        migrateTo("6");
        insertV6Data();
        insertLegacyBalance("2026-01-01", 1, false);
        insertLegacyBalance("2026-01-01", 2, true);
        insertLegacyBalance("2026-01-02", 1, true);
        List<Map<String, Object>> before = balanceRows();
        assertThat(before).hasSize(3);

        migrateTo("7");

        List<Map<String, Object>> after = balanceRows();
        assertThat(after).hasSize(3);
        for (int i = 0; i < before.size(); i++) {
            assertThat(withoutNewColumns(after.get(i))).as("linha %d (colunas antigas)", i).isEqualTo(before.get(i));
            assertThat(after.get(i).get("cycle_day_tr")).as("cycle_day_tr mantida").isEqualTo(3);
            assertThat(after.get(i).get("cycle_day")).isNull();
            assertThat(after.get(i).get("min_irrigation_interval_days")).isNull();
            assertThat(after.get(i).get("days_since_reference")).isNull();
        }
        assertThat(after).extracting(row -> row.get("is_current")).containsExactly(false, true, true);
    }

    @Test
    void historyIsOneToSevenAndChecksumsOfV1ToV6AreUnchanged() {
        migrateTo("6");
        List<Map<String, Object>> before = db.queryForList("SELECT version, checksum FROM flyway_schema_history "
                + "WHERE version IS NOT NULL ORDER BY installed_rank");
        assertThat(before).hasSize(6);

        migrateTo("7");

        List<Map<String, Object>> history = db.queryForList("SELECT version, checksum, success "
                + "FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank");
        assertThat(history).extracting(row -> row.get("version")).containsExactly("1", "2", "3", "4", "5", "6", "7");
        assertThat(history).allSatisfy(row -> assertThat(row.get("success")).isEqualTo(true));
        assertThat(history.subList(0, 6)).extracting(row -> row.get("checksum"))
                .containsExactlyElementsOf(before.stream().map(row -> row.get("checksum")).toList());
    }

    @Test
    void v7DoesNotMentionTheNamesRenamedByV8() throws Exception {
        String sql = new String(getClass().getResourceAsStream(
                "/db/migration/V7__management_plan_min_irrigation_interval.sql").readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8);

        assertThat(sql).doesNotContain("applied_irrigation").doesNotContain("ideal_irrigation")
                .doesNotContain("irrigation_date").doesNotContainIgnoringCase("UPDATE daily_water_balance");
    }

    // ------------------------------------------------------------------------------------
    // Plano
    // ------------------------------------------------------------------------------------

    @Test
    void planDefaultWasDroppedSoInsertWithoutTrFails() {
        prepareV7();
        UUID otherArea = UUID.randomUUID();
        db.update("INSERT INTO areas (id, name) VALUES (?, 'Outra')", otherArea);

        assertViolation(() -> db.update("INSERT INTO management_plans (area_id, crop_id, soil_profile_id, "
                + "start_date, f_factor, sprinkler_rate_mm_h) VALUES (?, ?, ?, '2026-02-01', 0.5, 10)",
                otherArea, cropId, soilId), "min_irrigation_interval_days");
        assertThat(db.queryForObject("SELECT column_default FROM information_schema.columns "
                + "WHERE table_name = 'management_plans' AND column_name = 'min_irrigation_interval_days'",
                String.class)).isNull();
    }

    @Test
    void planCheckAcceptsOneAndTenAndRejectsZeroAndEleven() {
        prepareV7();
        String insert = "INSERT INTO management_plans (area_id, crop_id, soil_profile_id, start_date, end_date, "
                + "f_factor, sprinkler_rate_mm_h, min_irrigation_interval_days) "
                + "VALUES (?, ?, ?, ?::date, ?::date, 0.5, 10, ?)";
        db.update(insert, areaId, cropId, soilId, "2025-01-01", "2025-01-31", 1);
        db.update(insert, areaId, cropId, soilId, "2025-02-01", "2025-02-28", 10);

        for (int invalid : new int[]{0, 11, -1}) {
            assertViolation(() -> db.update(insert, areaId, cropId, soilId, "2025-03-01", "2025-03-31", invalid),
                    "chk_management_plans_min_irrigation_interval");
        }
    }

    // ------------------------------------------------------------------------------------
    // Balanço: CHECKs
    // ------------------------------------------------------------------------------------

    @Test
    void balanceAcceptsDerivedContextAndTheBoundaryValues() {
        prepareV7();

        insertDerivedBalance("2026-02-01", 1, true, null, 1, 1, 0, false);
        insertDerivedBalance("2026-02-02", 1, true, null, 11, 10, 10, true);
        insertDerivedBalance("2026-02-03", 1, true, null, 5, 4, 4, true);

        assertThat(db.queryForObject("SELECT count(*) FROM daily_water_balance", Integer.class)).isEqualTo(3);
    }

    @Test
    void balanceRejectsOutOfRangeContextValues() {
        prepareV7();

        assertViolation(() -> insertDerivedBalance("2026-02-01", 1, true, null, 0, 4, 0, false),
                "chk_daily_water_balance_cycle_day_derived");
        assertViolation(() -> insertDerivedBalance("2026-02-01", 1, true, null, 5, 0, 1, false),
                "chk_daily_water_balance_min_interval");
        assertViolation(() -> insertDerivedBalance("2026-02-01", 1, true, null, 5, 11, 1, false),
                "chk_daily_water_balance_min_interval");
        assertViolation(() -> insertDerivedBalance("2026-02-01", 1, true, null, 5, 4, -1, false),
                "chk_daily_water_balance_days_since_reference");
        assertViolation(() -> insertDerivedBalance("2026-02-01", 1, true, null, 5, 4, 5, false),
                "chk_daily_water_balance_days_since_reference");
    }

    @Test
    void balanceRequiresTheThreeContextColumnsTogetherOrNone() {
        prepareV7();

        assertViolation(() -> insertDerivedBalance("2026-02-01", 1, true, null, 5, null, 1, false),
                "chk_daily_water_balance_interval_all_or_none");
        assertViolation(() -> insertDerivedBalance("2026-02-01", 1, true, 3, 5, 4, null, false),
                "chk_daily_water_balance_interval_all_or_none");
    }

    @Test
    void balanceRequiresExactlyOneCycleDayOrigin() {
        prepareV7();

        assertViolation(() -> insertDerivedBalance("2026-02-01", 1, true, 3, 5, 4, 1, false),
                "chk_daily_water_balance_single_cycle_day_origin");
        assertViolation(() -> insertDerivedBalance("2026-02-01", 1, true, null, null, null, null, false),
                "chk_daily_water_balance_single_cycle_day_origin");
        // origem legada sozinha continua válida (cycle_day_tr preenchido, contexto nulo)
        insertDerivedBalance("2026-02-02", 1, true, 3, null, null, null, false);
    }

    // ------------------------------------------------------------------------------------
    // Índice parcial
    // ------------------------------------------------------------------------------------

    @Test
    void partialIndexForTheLastRecommendationExistsWithTheExpectedPredicate() {
        prepareV7();

        List<String> definitions = db.queryForList("SELECT indexdef FROM pg_indexes WHERE tablename = "
                + "'daily_water_balance' AND indexname = 'idx_daily_water_balance_plan_recommended'", String.class);

        assertThat(definitions).hasSize(1);
        assertThat(definitions.get(0)).doesNotContain("UNIQUE")
                .contains("(management_plan_id, balance_date)")
                .contains("WHERE (is_current AND irrigation_recommended)");
    }

    // ------------------------------------------------------------------------------------
    // Imutabilidade preservada pela V7
    // ------------------------------------------------------------------------------------

    @Test
    void updatingANewColumnOrTheLegacyCycleDayIsStillRejected() {
        migrateTo("6");
        insertV6Data();
        UUID legacy = insertLegacyBalance("2026-01-01", 1, true);
        migrateTo("7");
        UUID derived = insertDerivedBalance("2026-02-01", 1, true, null, 5, 4, 2, true);

        assertViolation(() -> db.update("UPDATE daily_water_balance SET cycle_day = 9 WHERE id = ?", derived),
                IMMUTABLE);
        assertViolation(() -> db.update("UPDATE daily_water_balance SET min_irrigation_interval_days = 7 "
                + "WHERE id = ?", derived), IMMUTABLE);
        assertViolation(() -> db.update("UPDATE daily_water_balance SET days_since_reference = 0 WHERE id = ?",
                derived), IMMUTABLE);
        assertViolation(() -> db.update("UPDATE daily_water_balance SET cycle_day_tr = 8 WHERE id = ?", legacy),
                IMMUTABLE);
        assertViolation(() -> db.update("UPDATE daily_water_balance SET cycle_day = 2, "
                + "min_irrigation_interval_days = 2, days_since_reference = 1, cycle_day_tr = NULL "
                + "WHERE id = ?", legacy), IMMUTABLE);
    }

    @Test
    void markingTheRevisionNotCurrentIsStillAcceptedAndDeleteIsStillRejected() {
        migrateTo("6");
        insertV6Data();
        UUID legacy = insertLegacyBalance("2026-01-01", 1, true);
        migrateTo("7");
        UUID derived = insertDerivedBalance("2026-02-01", 1, true, null, 5, 4, 2, true);

        assertThat(db.update("UPDATE daily_water_balance SET is_current = false WHERE id IN (?, ?)",
                legacy, derived)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT count(*) FROM daily_water_balance WHERE is_current", Integer.class))
                .isZero();

        assertViolation(() -> db.update("DELETE FROM daily_water_balance WHERE id = ?", legacy), IMMUTABLE);
        assertViolation(() -> db.update("DELETE FROM daily_water_balance WHERE id = ?", derived), IMMUTABLE);
        assertThat(db.queryForObject("SELECT count(*) FROM daily_water_balance", Integer.class)).isEqualTo(2);
    }

    @Test
    void v7DoesNotRecreateTheImmutabilityFunctions() {
        migrateTo("6");
        String deleteBefore = functionDefinition("reject_daily_water_balance_delete");
        String updateBefore = functionDefinition("reject_daily_water_balance_update");

        migrateTo("7");

        assertThat(functionDefinition("reject_daily_water_balance_delete")).isEqualTo(deleteBefore);
        assertThat(functionDefinition("reject_daily_water_balance_update")).isEqualTo(updateBefore);
    }

    private String functionDefinition(String name) {
        return db.queryForObject("SELECT pg_get_functiondef(oid) FROM pg_proc WHERE proname = ?", String.class, name);
    }

    // ------------------------------------------------------------------------------------
    // Atomicidade
    // ------------------------------------------------------------------------------------

    /**
     * Um objeto preexistente com o nome do índice da V7 (último comando da migração) faz a V7 falhar no fim.
     * Nada do que veio antes pode ficar: colunas, constraints e a remoção do NOT NULL são desfeitos.
     */
    @Test
    void aFailingV7IsFullyRolledBack() {
        migrateTo("6");
        insertV6Data();
        insertLegacyBalance("2026-01-01", 1, true);
        db.execute("CREATE INDEX idx_daily_water_balance_plan_recommended ON areas (name)");

        Throwable failure = catchThrowable(() -> migrateTo("7"));

        assertThat(failure).as("a V7 deveria falhar").isNotNull();
        assertThat(failure.getMessage()).contains("7");
        assertThat(db.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_name = "
                + "'management_plans' AND column_name = 'min_irrigation_interval_days'", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_name = "
                + "'daily_water_balance' AND column_name IN ('cycle_day', 'min_irrigation_interval_days', "
                + "'days_since_reference')", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT is_nullable FROM information_schema.columns WHERE table_name = "
                + "'daily_water_balance' AND column_name = 'cycle_day_tr'", String.class)).isEqualTo("NO");
        assertThat(db.queryForObject("SELECT count(*) FROM pg_constraint WHERE conname IN "
                + "('chk_management_plans_min_irrigation_interval', 'chk_daily_water_balance_cycle_day_derived', "
                + "'chk_daily_water_balance_single_cycle_day_origin')", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE version = '7' "
                + "AND success", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM daily_water_balance", Integer.class)).isEqualTo(1);
    }
}
