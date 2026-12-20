-- ============================================================================
-- V11: tempo de irrigação do pivô central e sistema de irrigação do balanço
--
-- Migração aditiva: só ADD COLUMN e ADD CONSTRAINT. Nenhum UPDATE (o trigger de
-- imutabilidade da V6 o recusaria), nenhum backfill, nenhuma coluna renomeada ou removida.
-- Balanços gravados antes desta versão ficam com as cinco colunas nulas.
--
-- O trigger de imutabilidade da V6 não é alterado: ele compara a linha inteira por
-- to_jsonb (menos is_current), então as colunas novas já ficam protegidas.
-- ============================================================================
ALTER TABLE daily_water_balance
    ADD COLUMN pivot_timing_status  VARCHAR(30)   NULL,
    ADD COLUMN pivot_speed_percent  INTEGER       NULL,
    ADD COLUMN pivot_depth_mm       NUMERIC(5, 1) NULL,
    ADD COLUMN pivot_lap_time_hours NUMERIC(6, 2) NULL,
    ADD COLUMN irrigation_system    VARCHAR(20)   NULL;

-- Sistema de irrigação do plano no momento do cálculo: SPRINKLER, CENTER_PIVOT ou nulo
-- (balanços anteriores).
ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_irrigation_system CHECK (
        irrigation_system IS NULL OR irrigation_system IN ('SPRINKLER', 'CENTER_PIVOT'));

-- Resultado do pivô presente exige sistema CENTER_PIVOT na própria linha. Com
-- irrigation_system nulo, "= 'CENTER_PIVOT'" resultaria em NULL e o CHECK aceitaria a linha;
-- IS NOT DISTINCT FROM devolve falso nesse caso e recusa o nulo.
ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_pivot_system CHECK (
        pivot_timing_status IS NULL OR irrigation_system IS NOT DISTINCT FROM 'CENTER_PIVOT');

-- Tudo ou nada: as quatro colunas do pivô são preenchidas juntas ou ficam todas nulas.
-- Esta constraint garante que, com status presente, velocidade, lâmina e tempo de volta não
-- são nulos; por isso as constraints _values, _reirrigation e _operating_time, que usam
-- comparações sujeitas a NULL, nunca avaliam a linha com valores nulos do pivô. As colunas
-- irrigation_recommended e operating_time_hours são NOT NULL desde a V6.
ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_pivot_all_or_none CHECK (
        (pivot_timing_status IS NULL) = (pivot_speed_percent IS NULL)
        AND (pivot_timing_status IS NULL) = (pivot_depth_mm IS NULL)
        AND (pivot_timing_status IS NULL) = (pivot_lap_time_hours IS NULL));

-- Status válido.
ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_pivot_status CHECK (
        pivot_timing_status IS NULL
        OR pivot_timing_status IN ('CONFIGURATION_FOUND', 'REIRRIGATION_REQUIRED'));

-- Valores plausíveis, e somente em dia com irrigação recomendada.
ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_pivot_values CHECK (
        pivot_timing_status IS NULL
        OR (irrigation_recommended
            AND pivot_speed_percent BETWEEN 10 AND 100
            AND pivot_depth_mm > 0
            AND pivot_lap_time_hours > 0));

-- REIRRIGATION_REQUIRED só com a configuração máxima da tabela (10 %, 22,0 mm, 74,40 h).
ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_pivot_reirrigation CHECK (
        pivot_timing_status IS DISTINCT FROM 'REIRRIGATION_REQUIRED'
        OR (pivot_speed_percent = 10 AND pivot_depth_mm = 22.0 AND pivot_lap_time_hours = 74.40));

-- Com resultado do pivô, o tempo de funcionamento é igual ao tempo de volta. Salvaguarda
-- adicional; o nome leva "pivot_" porque a V6 já tem chk_daily_water_balance_operating_time.
ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_pivot_operating_time CHECK (
        pivot_timing_status IS NULL OR operating_time_hours = pivot_lap_time_hours);
