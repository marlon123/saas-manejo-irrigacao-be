package com.irrigation.presentation;

import com.jayway.jsonpath.JsonPath;
import org.flywaydb.core.Flyway;
import com.irrigation.support.AuthenticatedMockMvcConfig;
import com.irrigation.support.TestUsers;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Leitura pela API de um balanço gravado antes da V8 (tarefa 6.5, Fase 9). Um banco isolado vai até a V7 e recebe
 * um balanço com IM 2,750 e {@code ideal_irrigation_mm} 8,000. A aplicação sobe sobre esse banco, o Flyway aplica
 * a V8 na inicialização e {@code GET .../water-balance/{date}} devolve os mesmos valores com os nomes novos.
 *
 * <p>Não estende {@code PostgresIntegrationTest}: o banco e o contexto são próprios.
 *
 * <p><strong>Validates: Requirements 2.14, 2.15, 3.4, 3.10, 3.11</strong>
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@Import(AuthenticatedMockMvcConfig.class)
class LegacyBalanceBeforeV8ApiIntegrationTest {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    private static final UUID AREA_ID = UUID.randomUUID();
    private static String url;

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void legacyDatabase(DynamicPropertyRegistry registry) {
        JdbcTemplate admin = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        String name = "v7_" + UUID.randomUUID().toString().replace("-", "");
        admin.execute("CREATE DATABASE " + name);
        url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + name);
        Flyway.configure().dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").target("7").load().migrate();
        JdbcTemplate legacy = new JdbcTemplate(new DriverManagerDataSource(url, POSTGRES.getUsername(),
                POSTGRES.getPassword()));
        insertV7Balance(legacy);
        // A V16 exige proprietário nas linhas existentes. Aplica até a V15, grava a conta do usuário simulado e
        // preenche owner_id (a V16 usa ADD COLUMN IF NOT EXISTS), como um operador faria ao adotar dados antigos.
        Flyway.configure().dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").target("15").load().migrate();
        TestUsers.insertAccounts(legacy);
        for (String table : new String[] {"areas", "crops", "soil_profiles"}) {
            legacy.execute("ALTER TABLE " + table + " ADD COLUMN IF NOT EXISTS owner_id UUID");
            legacy.update("UPDATE " + table + " SET owner_id = ?", TestUsers.USER.getId());
        }

        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    /** Dados no formato da V7: tabela, colunas e valores com os nomes antigos. */
    private static void insertV7Balance(JdbcTemplate db) {
        UUID soilId = UUID.randomUUID();
        UUID cropId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        db.update("INSERT INTO areas (id, name) VALUES (?, 'Talhão antigo')", AREA_ID);
        db.update("INSERT INTO soil_profiles (id, soil_type, bulk_density) VALUES (?, 'Argiloso', 1.300)", soilId);
        db.update("INSERT INTO crops (id, name) VALUES (?, 'Milho')", cropId);
        db.update("INSERT INTO management_plans (id, area_id, crop_id, soil_profile_id, start_date, "
                + "f_factor, sprinkler_rate_mm_h, min_irrigation_interval_days) "
                + "VALUES (?, ?, ?, ?, '2026-01-01', 0.5000, 6.0000, 4)", planId, AREA_ID, cropId, soilId);
        db.update("INSERT INTO applied_irrigation (id, area_id, irrigation_date, applied_irrigation_mm) "
                + "VALUES (?, ?, '2026-01-02', 2.750)", UUID.randomUUID(), AREA_ID);
        db.update("INSERT INTO daily_water_balance (id, area_id, balance_date, crop_id, soil_profile_id, "
                + "management_plan_id, cycle_day, min_irrigation_interval_days, days_since_reference, "
                + "etp_mm, precipitation_mm, applied_irrigation_mm, field_capacity_pct, wilting_point_pct, "
                + "bulk_density_g_cm3, root_depth_mm, kc, f_factor, sprinkler_rate_mm_h, etc_mm, cad_mm, "
                + "afd_initial_mm, afd_final_mm, ideal_irrigation_mm, irrigation_recommended, "
                + "operating_time_hours, methodology_id, methodology_version, revision, is_current) "
                + "VALUES (?, ?, '2026-01-02', ?, ?, ?, 5, 4, 2, 5.000, 0.000, 2.750, 30.00, 15.00, 1.200, "
                + "400.00, 0.80, 0.5000, 6.0000, 4, 72, 36, 32, 8.000, false, 0, 'water-balance', '2.0', 1, true)",
                UUID.randomUUID(), AREA_ID, cropId, soilId, planId);
    }

    @Autowired
    MockMvc mvc;

    @Test
    void balanceStoredBeforeV8IsServedWithTheNewNamesAndTheSameValues() throws Exception {
        String json = mvc.perform(get("/api/v1/areas/" + AREA_ID + "/water-balance/2026-01-02"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(new BigDecimal(JsonPath.read(json, "$.inputs.manualIrrigationMm").toString()))
                .isEqualByComparingTo("2.75");
        assertThat(new BigDecimal(JsonPath.read(json, "$.results.waterDeficitMm").toString()))
                .isEqualByComparingTo("8.00");
        assertThat(json).doesNotContain("appliedIrrigation").doesNotContain("idealIrrigation");
    }
}
