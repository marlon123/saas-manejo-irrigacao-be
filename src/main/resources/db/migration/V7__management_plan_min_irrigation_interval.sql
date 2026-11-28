-- ============================================================================
-- V7: intervalo mínimo de rega (TR) no plano de manejo e contexto do ciclo no balanço
--
-- Só DDL. Nenhum UPDATE em daily_water_balance (o trigger de imutabilidade da V6 o recusaria)
-- e nenhuma função ou trigger é recriado: as colunas novas entram sozinhas na comparação
-- to_jsonb(OLD) - 'is_current' da função reject_daily_water_balance_update().
--
-- - management_plans: TR obrigatório, de 1 a 10 dias. Linhas existentes recebem 1 pelo DEFAULT,
--   que é removido em seguida para a API ser obrigada a informar o valor.
-- - daily_water_balance: cycle_day, min_irrigation_interval_days e days_since_reference, anuláveis
--   (nulas nas linhas gravadas antes desta migração). cycle_day_tr deixa de ser obrigatória e
--   fica só como dado histórico das linhas antigas, sem backfill.
-- - Esta migração não cita a tabela da entrada manual de irrigação nem as colunas de snapshot
--   dela e do déficit hídrico, para a renomeação posterior (V8) não depender daqui.
-- ============================================================================

-- Plano: TR obrigatório; linhas existentes recebem 1 pelo DEFAULT (sem UPDATE)
ALTER TABLE management_plans
    ADD COLUMN min_irrigation_interval_days INTEGER NOT NULL DEFAULT 1;
ALTER TABLE management_plans
    ALTER COLUMN min_irrigation_interval_days DROP DEFAULT;
ALTER TABLE management_plans
    ADD CONSTRAINT chk_management_plans_min_irrigation_interval
    CHECK (min_irrigation_interval_days BETWEEN 1 AND 10);

-- Balanço: cycle_day_tr deixa de ser obrigatória; colunas novas anuláveis
ALTER TABLE daily_water_balance ALTER COLUMN cycle_day_tr DROP NOT NULL;
ALTER TABLE daily_water_balance
    ADD COLUMN cycle_day                    INTEGER NULL,
    ADD COLUMN min_irrigation_interval_days INTEGER NULL,
    ADD COLUMN days_since_reference         INTEGER NULL;

ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_cycle_day_derived
        CHECK (cycle_day IS NULL OR cycle_day >= 1),
    ADD CONSTRAINT chk_daily_water_balance_min_interval
        CHECK (min_irrigation_interval_days IS NULL OR min_irrigation_interval_days BETWEEN 1 AND 10),
    ADD CONSTRAINT chk_daily_water_balance_days_since_reference
        CHECK (days_since_reference IS NULL OR (days_since_reference >= 0 AND days_since_reference < cycle_day)),
    ADD CONSTRAINT chk_daily_water_balance_interval_all_or_none
        CHECK ((cycle_day IS NULL) = (min_irrigation_interval_days IS NULL)
           AND (cycle_day IS NULL) = (days_since_reference IS NULL)),
    -- Origem única do dia do ciclo: derivado (cycle_day) ou legado (cycle_day_tr), nunca os dois nem nenhum
    ADD CONSTRAINT chk_daily_water_balance_single_cycle_day_origin
        CHECK ((cycle_day IS NULL) <> (cycle_day_tr IS NULL));

-- Consulta do dia de referência: último dia corrente recomendado do plano
CREATE INDEX idx_daily_water_balance_plan_recommended
    ON daily_water_balance (management_plan_id, balance_date)
    WHERE is_current AND irrigation_recommended;
