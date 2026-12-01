package com.irrigation.infrastructure.persistence;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Migração V7 para V8 (IR vira IM e I vira DH, só {@code RENAME}) sobre dados da V7.
 *
 * <p>Não sobe a aplicação: usa um PostgreSQL próprio e o Flyway direto, um banco isolado por teste.
 * Assim a classe roda mesmo quando as entidades ainda citam os nomes antigos ({@code ddl-auto: validate}).
 */
@Tag("integration")
class ManualIrrigationRenameMigrationIntegrationTest {

    private static final String IMMUTABLE = "immutable_daily_water_balance";
    private static final List<String> FUNCTIONS =
            List.of("reject_daily_water_balance_update", "reject_daily_water_balance_delete", "set_updated_at");

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        POSTGRES.start();
    }

    private String url;
    private JdbcTemplate db;

    private final UUID areaId = UUID.randomUUID();
    private final UUID soilId = UUID.randomUUID();
    private final UUID cropId = UUID.randomUUID();
    private final UUID planId = UUID.randomUUID();

    @BeforeEach
    void createIsolatedDatabase() {
        JdbcTemplate admin = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        String name = "v8_" + UUID.randomUUID().toString().replace("-", "");
        admin.execute("CREATE DATABASE " + name);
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

    // ------------------------------------------------------------------------------------
    // Dados no formato da V7
    // ------------------------------------------------------------------------------------

    private void insertV7Data() {
        db.update("INSERT INTO areas (id, name) VALUES (?, 'Talhão')", areaId);
        db.update("INSERT INTO soil_profiles (id, soil_type, bulk_density) VALUES (?, 'Argiloso', 1.300)", soilId);
        db.update("INSERT INTO crops (id, name) VALUES (?, 'Milho')", cropId);
        db.update("INSERT INTO management_plans (id, area_id, crop_id, soil_profile_id, start_date, "
                + "f_factor, sprinkler_rate_mm_h, min_irrigation_interval_days) "
                + "VALUES (?, ?, ?, ?, '2026-01-01', 0.5000, 6.0000, 4)", planId, areaId, cropId, soilId);
        db.update("INSERT INTO applied_irrigation (id, area_id, irrigation_date, applied_irrigation_mm, "
                + "created_at, updated_at) VALUES (?, ?, '2026-01-01', 0, '2000-01-01 10:00:00', "
                + "'2000-01-01 10:00:00')", UUID.randomUUID(), areaId);
        db.update("INSERT INTO applied_irrigation (id, area_id, irrigation_date, applied_irrigation_mm, "
                + "created_at, updated_at) VALUES (?, ?, '2026-01-02', 2.750, '2000-01-02 11:30:00', "
                + "'2000-01-03 12:45:00')", UUID.randomUUID(), areaId);
        // revisão não corrente, revisão corrente, balanço legado (cycle_day_tr) e balanço da V7 (cycle_day)
        insertBalance("2026-01-01", 1, false, true, "2.750", "4", false);
        insertBalance("2026-01-01", 2, true, true, "5.500", "7.25", true);
        insertBalance("2026-01-02", 1, true, true, "0.000", "0", false);
        insertBalance("2026-01-03", 1, true, false, "1.125", "12.3456789012345", true);
    }

    private void insertBalance(String date, int revision, boolean current, boolean legacy,
                               String manualMm, String deficitMm, boolean recommended) {
        db.update("INSERT INTO daily_water_balance (id, area_id, balance_date, crop_id, soil_profile_id, "
                + "management_plan_id, cycle_day_tr, cycle_day, min_irrigation_interval_days, "
                + "days_since_reference, etp_mm, precipitation_mm, applied_irrigation_mm, "
                + "field_capacity_pct, wilting_point_pct, bulk_density_g_cm3, root_depth_mm, kc, f_factor, "
                + "sprinkler_rate_mm_h, etc_mm, cad_mm, afd_initial_mm, afd_final_mm, ideal_irrigation_mm, "
                + "irrigation_recommended, operating_time_hours, methodology_id, methodology_version, "
                + "revision, is_current) VALUES (?, ?, ?::date, ?, ?, ?, ?, ?, ?, ?, 5.000, 0.000, "
                + "?::numeric, 30.00, 15.00, 1.200, 400.00, 0.80, 0.5000, 6.0000, 4, 72, 36, 32, "
                + "?::numeric, ?, 0.6666666667, 'water-balance', '2.0', ?, ?)",
                UUID.randomUUID(), areaId, date, cropId, soilId, planId,
                legacy ? 3 : null, legacy ? null : 5, legacy ? null : 4, legacy ? null : 2,
                manualMm, deficitMm, recommended, revision, current);
    }

    private void prepareV7() {
        migrateTo("7");
        insertV7Data();
    }

    private List<Map<String, Object>> balanceRows() {
        return db.queryForList("SELECT * FROM daily_water_balance ORDER BY balance_date, revision");
    }

    private static Map<String, Object> withNewNames(Map<String, Object> row) {
        Map<String, Object> copy = new LinkedHashMap<>();
        row.forEach((key, value) -> copy.put(switch (key) {
            case "applied_irrigation_mm" -> "manual_irrigation_mm";
            case "ideal_irrigation_mm" -> "water_deficit_mm";
            default -> key;
        }, value));
        return copy;
    }

    private String functionDefinition(String name) {
        return db.queryForObject("SELECT pg_get_functiondef(oid) FROM pg_proc WHERE proname = ?", String.class, name);
    }

    private List<Map<String, Object>> history() {
        return db.queryForList("SELECT version, checksum, success FROM flyway_schema_history "
                + "WHERE version IS NOT NULL ORDER BY installed_rank");
    }

    private void assertViolation(Runnable statement, String text) {
        assertThatThrownBy(statement::run).isInstanceOf(DataAccessException.class).hasMessageContaining(text);
    }

    private void assertImmutable(String sql, Object... args) {
        Throwable failure = catchThrowable(() -> db.update(sql, args));
        assertThat(failure).as(sql).isInstanceOf(DataAccessException.class).hasMessageContaining(IMMUTABLE);
        Throwable root = ((DataAccessException) failure).getMostSpecificCause();
        assertThat(((SQLException) root).getSQLState()).isEqualTo("23000");
    }

    // ------------------------------------------------------------------------------------
    // Dados preservados
    // ------------------------------------------------------------------------------------

    @Test
    void manualIrrigationKeepsEveryRowIdDateValueAndAuditTimestamp() {
        prepareV7();
        List<Map<String, Object>> before = db.queryForList(
                "SELECT id, area_id, irrigation_date, applied_irrigation_mm, created_at, updated_at "
                        + "FROM applied_irrigation ORDER BY irrigation_date");
        assertThat(before).hasSize(2);

        migrateTo("8");

        assertThat(db.queryForObject("SELECT to_regclass('applied_irrigation')", String.class)).isNull();
        List<Map<String, Object>> after = db.queryForList(
                "SELECT id, area_id, manual_irrigation_date AS irrigation_date, "
                        + "manual_irrigation_mm AS applied_irrigation_mm, created_at, updated_at "
                        + "FROM manual_irrigation ORDER BY manual_irrigation_date");
        assertThat(after).isEqualTo(before);
        assertThat(after.get(1).get("applied_irrigation_mm")).isEqualTo(new java.math.BigDecimal("2.750"));
    }

    @Test
    void balanceSnapshotKeepsEveryValueUnderTheNewColumnNames() {
        prepareV7();
        List<Map<String, Object>> before = balanceRows();
        assertThat(before).hasSize(4);

        migrateTo("8");

        List<Map<String, Object>> after = balanceRows();
        assertThat(after).hasSize(4);
        for (int i = 0; i < before.size(); i++) {
            assertThat(after.get(i)).as("linha %d", i).isEqualTo(withNewNames(before.get(i)));
        }
        assertThat(after).extracting(row -> row.get("is_current")).containsExactly(false, true, true, true);
        assertThat(after.get(1).get("manual_irrigation_mm")).isEqualTo(new java.math.BigDecimal("5.500"));
        assertThat(after.get(3).get("water_deficit_mm")).isEqualTo(new java.math.BigDecimal("12.3456789012345"));
    }

    // ------------------------------------------------------------------------------------
    // Nomes antigos e novos no catálogo
    // ------------------------------------------------------------------------------------

    @Test
    void noObjectKeepsTheOldNamesAndEveryNewNameExists() {
        prepareV7();

        migrateTo("8");

        assertThat(db.queryForList("SELECT c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
                + "WHERE n.nspname = 'public' AND (strpos(c.relname, 'applied_irrigation') > 0 "
                + "OR strpos(c.relname, 'ideal_irrigation') > 0)", String.class)).as("tabelas, índices, sequências")
                .isEmpty();
        // Só tabelas: o PostgreSQL não renomeia o nome interno da coluna dentro do índice (cosmético).
        assertThat(db.queryForList("SELECT a.attname FROM pg_attribute a JOIN pg_class c ON c.oid = a.attrelid "
                + "JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'public' AND c.relkind = 'r' "
                + "AND a.attnum > 0 "
                + "AND NOT a.attisdropped AND (strpos(a.attname, 'applied_irrigation') > 0 "
                + "OR strpos(a.attname, 'ideal_irrigation') > 0 OR a.attname = 'irrigation_date')", String.class))
                .as("colunas").isEmpty();
        assertThat(db.queryForList("SELECT conname FROM pg_constraint WHERE strpos(conname, 'applied_irrigation') > 0 "
                + "OR strpos(conname, 'ideal_irrigation') > 0", String.class)).as("constraints").isEmpty();
        assertThat(db.queryForList("SELECT tgname FROM pg_trigger WHERE NOT tgisinternal AND "
                + "(strpos(tgname, 'applied_irrigation') > 0 OR strpos(tgname, 'ideal_irrigation') > 0)",
                String.class)).as("triggers").isEmpty();

        assertThat(db.queryForObject("SELECT to_regclass('manual_irrigation')", String.class)).isNotNull();
        assertThat(db.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_name = 'manual_irrigation'", String.class))
                .contains("manual_irrigation_mm", "manual_irrigation_date");
        assertThat(db.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_name = 'daily_water_balance'", String.class))
                .contains("manual_irrigation_mm", "water_deficit_mm");
        assertThat(db.queryForList("SELECT conname FROM pg_constraint WHERE conrelid = 'manual_irrigation'::regclass",
                String.class)).containsExactlyInAnyOrder("manual_irrigation_pkey", "fk_manual_irrigation_area",
                "uq_manual_irrigation_area_date", "chk_manual_irrigation_mm");
        assertThat(db.queryForList("SELECT indexname FROM pg_indexes WHERE tablename = 'manual_irrigation'",
                String.class)).containsExactlyInAnyOrder("manual_irrigation_pkey", "uq_manual_irrigation_area_date");
        assertThat(db.queryForList("SELECT tgname FROM pg_trigger WHERE tgrelid = 'manual_irrigation'::regclass "
                + "AND NOT tgisinternal", String.class)).containsExactly("trg_manual_irrigation_updated_at");
    }

    @Test
    void noConstraintOrIndexOfTheBalanceTableCollidesWithTheForeignKeyTranslator() {
        prepareV7();

        migrateTo("8");

        assertThat(db.queryForList("SELECT conname FROM pg_constraint WHERE conrelid = 'daily_water_balance'::regclass "
                + "AND strpos(conname, 'manual_irrigation') > 0", String.class)).isEmpty();
        assertThat(db.queryForList("SELECT indexname FROM pg_indexes WHERE tablename = 'daily_water_balance' "
                + "AND strpos(indexname, 'manual_irrigation') > 0", String.class)).isEmpty();
        assertThat(db.queryForList("SELECT conname FROM pg_constraint WHERE conrelid = 'manual_irrigation'::regclass "
                + "AND (strpos(conname, 'management_plan') > 0 OR strpos(conname, 'daily_weather') > 0 "
                + "OR strpos(conname, 'water_balance') > 0)", String.class)).isEmpty();
    }

    @Test
    void partialIndexForTheLastRecommendationAndTheOtherBalanceIndexesAreUntouched() {
        prepareV7();
        List<Map<String, Object>> before = db.queryForList(
                "SELECT indexname, indexdef FROM pg_indexes WHERE tablename = 'daily_water_balance' ORDER BY indexname");

        migrateTo("8");

        List<Map<String, Object>> after = db.queryForList(
                "SELECT indexname, indexdef FROM pg_indexes WHERE tablename = 'daily_water_balance' ORDER BY indexname");
        assertThat(after).isEqualTo(before);
        assertThat(after).extracting(row -> row.get("indexname")).contains("idx_daily_water_balance_plan_recommended");
        assertThat(after.stream().filter(r -> r.get("indexname").equals("idx_daily_water_balance_plan_recommended"))
                .findFirst().orElseThrow().get("indexdef").toString())
                .contains("(management_plan_id, balance_date)").contains("WHERE (is_current AND irrigation_recommended)");
    }

    // ------------------------------------------------------------------------------------
    // Imutabilidade e funções
    // ------------------------------------------------------------------------------------

    @Test
    void immutabilityFunctionsAndUpdatedAtFunctionAreIdenticalBeforeAndAfter() {
        migrateTo("7");
        Map<String, String> before = new LinkedHashMap<>();
        FUNCTIONS.forEach(name -> before.put(name, functionDefinition(name)));

        migrateTo("8");

        FUNCTIONS.forEach(name -> assertThat(functionDefinition(name)).as(name).isEqualTo(before.get(name)));
    }

    @Test
    void immutabilityTriggersStillRejectUpdateAndDeleteButAcceptMarkingNotCurrent() {
        prepareV7();
        migrateTo("8");
        assertThat(db.queryForList("SELECT tgname FROM pg_trigger WHERE tgrelid = 'daily_water_balance'::regclass "
                + "AND NOT tgisinternal", String.class)).containsExactlyInAnyOrder(
                "trg_daily_water_balance_no_update", "trg_daily_water_balance_no_delete");
        UUID current = db.queryForObject("SELECT id FROM daily_water_balance WHERE balance_date = '2026-01-02' "
                + "AND is_current", UUID.class);

        assertImmutable("UPDATE daily_water_balance SET manual_irrigation_mm = 9 WHERE id = ?", current);
        assertImmutable("UPDATE daily_water_balance SET water_deficit_mm = 9 WHERE id = ?", current);
        assertImmutable("UPDATE daily_water_balance SET etp_mm = 9 WHERE id = ?", current);
        assertImmutable("UPDATE daily_water_balance SET is_current = false, manual_irrigation_mm = 9 WHERE id = ?",
                current);
        assertImmutable("DELETE FROM daily_water_balance WHERE id = ?", current);

        assertThat(db.update("UPDATE daily_water_balance SET is_current = false WHERE id = ?", current)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT count(*) FROM daily_water_balance", Integer.class)).isEqualTo(4);
    }

    // ------------------------------------------------------------------------------------
    // Comportamento sob os nomes novos
    // ------------------------------------------------------------------------------------

    @Test
    void renamedConstraintsAndTriggerBehaveAsBefore() {
        prepareV7();
        migrateTo("8");
        String insert = "INSERT INTO manual_irrigation (area_id, manual_irrigation_date, manual_irrigation_mm) "
                + "VALUES (?, ?::date, ?::numeric)";

        assertViolation(() -> db.update(insert, areaId, "2026-01-01", "1"), "uq_manual_irrigation_area_date");
        assertViolation(() -> db.update(insert, areaId, "2026-02-01", "-0.001"), "chk_manual_irrigation_mm");
        assertThat(db.update(insert, areaId, "2026-02-01", "0")).isEqualTo(1);
        assertViolation(() -> db.update(insert, UUID.randomUUID(), "2026-02-01", "1"), "fk_manual_irrigation_area");

        db.update("UPDATE manual_irrigation SET manual_irrigation_mm = 9 WHERE manual_irrigation_date = '2026-01-02'");
        assertThat(db.queryForObject("SELECT updated_at > '2001-01-01' FROM manual_irrigation "
                + "WHERE manual_irrigation_date = '2026-01-02'", Boolean.class)).isTrue();
        assertThat(db.queryForObject("SELECT created_at FROM manual_irrigation "
                + "WHERE manual_irrigation_date = '2026-01-02'", java.sql.Timestamp.class).toString())
                .startsWith("2000-01-02 11:30:00");
    }

    // ------------------------------------------------------------------------------------
    // Histórico do Flyway
    // ------------------------------------------------------------------------------------

    @Test
    void historyIsOneToEightAndChecksumsOfV1ToV7AreUnchanged() {
        migrateTo("7");
        List<Map<String, Object>> before = history();
        assertThat(before).hasSize(7);

        migrateTo("8");

        List<Map<String, Object>> after = history();
        assertThat(after).extracting(row -> row.get("version")).containsExactly("1", "2", "3", "4", "5", "6", "7", "8");
        assertThat(after).allSatisfy(row -> assertThat(row.get("success")).isEqualTo(true));
        assertThat(after.subList(0, 7)).extracting(row -> row.get("checksum"))
                .containsExactlyElementsOf(before.stream().map(row -> row.get("checksum")).toList());
    }

    @Test
    void v8AppliesOnAnEmptyDatabaseFromScratch() {
        migrateTo("8");

        assertThat(history()).extracting(row -> row.get("version"))
                .containsExactly("1", "2", "3", "4", "5", "6", "7", "8");
        assertThat(db.queryForObject("SELECT count(*) FROM manual_irrigation", Integer.class)).isZero();
    }

    // ------------------------------------------------------------------------------------
    // Texto da migração e atomicidade
    // ------------------------------------------------------------------------------------

    @Test
    void v8HasOnlyRenameStatements() throws Exception {
        String sql = new String(getClass().getResourceAsStream("/db/migration/"
                + "V8__rename_applied_irrigation_to_manual_irrigation_and_ideal_irrigation_to_water_deficit.sql")
                .readAllBytes(), StandardCharsets.UTF_8);
        StringBuilder code = new StringBuilder();
        for (String line : sql.split("\\R")) {
            if (!line.trim().startsWith("--")) {
                code.append(line).append('\n');
            }
        }

        List<String> statements = new ArrayList<>();
        for (String statement : code.toString().split(";")) {
            if (!statement.isBlank()) {
                statements.add(statement.trim().replaceAll("\\s+", " "));
            }
        }

        assertThat(statements).hasSize(10).allSatisfy(statement -> assertThat(statement)
                .matches("ALTER (TABLE|TRIGGER) .* RENAME (TO|COLUMN|CONSTRAINT|TO) .*"));
        assertThat(code.toString()).doesNotContainPattern("(?i)\\b(UPDATE|DROP|DELETE|INSERT|CREATE)\\b");
    }

    /**
     * Uma coluna {@code water_deficit_mm} preexistente faz o último RENAME falhar. Nenhum dos anteriores
     * pode permanecer, e a V8 não pode constar como aplicada.
     */
    @Test
    void aFailingV8IsFullyRolledBack() {
        prepareV7();
        db.execute("ALTER TABLE daily_water_balance ADD COLUMN water_deficit_mm NUMERIC NULL");
        List<Map<String, Object>> balancesBefore = balanceRows();

        Throwable failure = catchThrowable(() -> migrateTo("8"));

        assertThat(failure).as("a V8 deveria falhar").isNotNull();
        assertThat(failure.getMessage()).contains("8");
        assertThat(db.queryForObject("SELECT to_regclass('applied_irrigation')", String.class)).isNotNull();
        assertThat(db.queryForObject("SELECT to_regclass('manual_irrigation')", String.class)).isNull();
        assertThat(db.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_name = 'applied_irrigation'", String.class))
                .contains("applied_irrigation_mm", "irrigation_date");
        assertThat(db.queryForList("SELECT conname FROM pg_constraint WHERE conrelid = 'applied_irrigation'::regclass",
                String.class)).contains("applied_irrigation_pkey", "chk_applied_irrigation_mm");
        assertThat(db.queryForList("SELECT tgname FROM pg_trigger WHERE tgrelid = 'applied_irrigation'::regclass "
                + "AND NOT tgisinternal", String.class)).containsExactly("trg_applied_irrigation_updated_at");
        assertThat(db.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_name = 'daily_water_balance'", String.class))
                .contains("applied_irrigation_mm", "ideal_irrigation_mm").doesNotContain("manual_irrigation_mm");
        assertThat(balanceRows()).isEqualTo(balancesBefore);
        assertThat(db.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE version = '8' AND success",
                Integer.class)).isZero();
    }
}
