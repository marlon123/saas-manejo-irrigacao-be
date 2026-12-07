-- ============================================================================
-- V9: Lâmina Aplicada (LA) e ajuste do contexto do ciclo
--
-- - daily_water_balance: nova coluna applied_depth (LA do dia = IM + DH quando
--   recomendado; 0 quando não). NUMERIC sem escala, como os demais resultados,
--   anulável: linhas anteriores à V9 não têm LA registrado e são lidas como 0.
--   Nenhum UPDATE/backfill (o trigger de imutabilidade da V6 o recusaria e a
--   spec proíbe recalcular históricos).
-- - O conceito de "dias desde a referência" foi removido: days_since_reference
--   deixa de ser gravado e a constraint que o amarrava a cycle_day e TR cai.
--   A coluna permanece como dado legado (anulável, já era).
-- - O índice parcial idx_daily_water_balance_plan_recommended servia apenas à
--   consulta do dia de referência (findLastRecommendedDate), também removida.
-- ============================================================================

ALTER TABLE daily_water_balance
    ADD COLUMN applied_depth NUMERIC NULL,
    ADD COLUMN first_day_of_first_plan BOOLEAN NULL;

-- cycle_day e min_irrigation_interval_days continuam pareados (ambos nulos em
-- balanço legado, ambos presentes nos novos); days_since_reference fica livre.
ALTER TABLE daily_water_balance
    DROP CONSTRAINT chk_daily_water_balance_interval_all_or_none;

ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_cycle_context_pair
        CHECK ((cycle_day IS NULL) = (min_irrigation_interval_days IS NULL));

ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_applied_depth
        CHECK (applied_depth IS NULL OR applied_depth >= 0);

DROP INDEX IF EXISTS idx_daily_water_balance_plan_recommended;
