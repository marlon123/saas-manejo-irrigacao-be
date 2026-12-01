package com.irrigation.infrastructure.persistence.repository;

import com.irrigation.domain.exception.BusinessRuleException;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Testes unitários do {@link ForeignKeyViolationTranslator} com exceções simuladas (Req 1.13, 2.9, 3.5, 16.6).
 */
class ForeignKeyViolationTranslatorTest {

    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private static DataIntegrityViolationException hibernateFk(String constraint, String sqlState) {
        SQLException sql = new SQLException("violação", sqlState);
        return new DataIntegrityViolationException("erro",
                new ConstraintViolationException("violação", sql, constraint));
    }

    private static String translate(RuntimeException error) {
        BusinessRuleException result = ForeignKeyViolationTranslator.translate(error, "a área", ID);
        assertThat(result).isNotNull();
        return result.getMessage();
    }

    @Test
    void mapsEachConstraintNameToItsReferenceType() {
        assertThat(translate(hibernateFk("fk_management_plans_area", "23503"))).contains("planos de manejo");
        assertThat(translate(hibernateFk("fk_daily_weather_area", "23503"))).contains("dados meteorológicos diários");
        assertThat(translate(hibernateFk("fk_manual_irrigation_area", "23503"))).contains("irrigações manuais");
        assertThat(translate(hibernateFk("fk_daily_water_balance_area", "23503"))).contains("balanços hídricos");
        assertThat(translate(hibernateFk("fk_recommendations_area", "23503"))).contains("recomendações de irrigação");
        assertThat(translate(hibernateFk("fk_other", "23503"))).contains("registros");
    }

    @Test
    void everyBalanceTableConstraintIsTranslatedAsBalancesNeverAsManualIrrigations() {
        // colisão de nomes e ordem dos ramos: nenhuma constraint de daily_water_balance cita manual_irrigation
        for (String name : new String[]{"fk_daily_water_balance_area", "fk_daily_water_balance_crop",
                "fk_daily_water_balance_plan", "fk_daily_water_balance_soil_profile"}) {
            assertThat(translate(hibernateFk(name, "23503"))).as(name)
                    .contains("balanços hídricos").doesNotContain("irrigações manuais");
        }
    }

    @Test
    void theOldAppliedIrrigationConstraintNameIsNoLongerRecognized() {
        assertThat(translate(hibernateFk("fk_applied_irrigation_area", "23503")))
                .doesNotContain("irrigações manuais").contains("registros");
    }

    @Test
    void messageIncludesEntityLabelAndId() {
        assertThat(translate(hibernateFk("fk_recommendations_area", "23503")))
                .contains("a área").contains(ID.toString());
    }

    @Test
    void usesUppercaseConstraintNameCaseInsensitively() {
        assertThat(translate(hibernateFk("FK_MANAGEMENT_PLANS_AREA", "23503"))).contains("planos de manejo");
    }

    @Test
    void translatesPlainSqlExceptionAndReadsConstraintFromMessage() {
        SQLException sql = new SQLException(
                "ERROR: update or delete on table \"areas\" violates foreign key constraint "
                        + "\"fk_manual_irrigation_area\" on table \"manual_irrigation\"", "23503");
        assertThat(translate(new DataIntegrityViolationException("erro", sql))).contains("irrigações manuais");
    }

    @Test
    void fallsBackToGenericReferenceWhenConstraintIsUnknown() {
        SQLException sql = new SQLException("violação sem nome", "23503");
        assertThat(translate(new DataIntegrityViolationException("erro", sql))).contains("registros");
    }

    @Test
    void returnsNullWhenSqlStateIsNotForeignKey() {
        assertThat(ForeignKeyViolationTranslator.translate(
                hibernateFk("uq_areas_name", "23505"), "a área", ID)).isNull();
        assertThat(ForeignKeyViolationTranslator.translate(
                new DataIntegrityViolationException("erro", new SQLException("x", "23505")), "a área", ID)).isNull();
    }

    @Test
    void returnsNullWhenThereIsNoSqlCause() {
        assertThat(ForeignKeyViolationTranslator.translate(
                new IllegalStateException("sem causa"), "a área", ID)).isNull();
        assertThat(ForeignKeyViolationTranslator.translate(
                new IllegalStateException(), "a área", ID)).isNull();
    }
}
