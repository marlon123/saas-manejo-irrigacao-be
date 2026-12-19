-- ============================================================================
-- V10: sistema de irrigação no plano de manejo
--
-- Só DDL. Nenhum UPDATE, nenhuma tabela de balanço é tocada (nenhum balanço gravado é
-- alterado ou recriado) e nada é copiado de areas.irrigation_system_type.
--
-- - management_plans: sistema de irrigação obrigatório (SPRINKLER ou CENTER_PIVOT). Linhas
--   existentes recebem SPRINKLER pelo DEFAULT, que é removido em seguida para a API ser
--   obrigada a informar o valor.
-- ============================================================================
ALTER TABLE management_plans
    ADD COLUMN irrigation_system VARCHAR(20) NOT NULL DEFAULT 'SPRINKLER';
ALTER TABLE management_plans
    ALTER COLUMN irrigation_system DROP DEFAULT;
ALTER TABLE management_plans
    ADD CONSTRAINT chk_management_plans_irrigation_system
    CHECK (irrigation_system IN ('SPRINKLER', 'CENTER_PIVOT'));
