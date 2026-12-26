-- V13: taxa do aspersor opcional no plano de pivô central (spec water-balance-plan-chain-independence,
-- Requisito 9).
--
-- - management_plans.sprinkler_rate_mm_h passa a aceitar nulo, só em plano CENTER_PIVOT (o tempo do pivô vem
--   da tabela do pivô). O CHECK de faixa existente (> 0 e <= 500) continua valendo quando há valor.
-- - daily_water_balance.sprinkler_rate_mm_h (instantâneo do plano) passa a aceitar nulo, só em balanço com
--   irrigation_system = 'CENTER_PIVOT'. Balanços anteriores têm a taxa preenchida e continuam válidos.
-- Só DDL: nenhuma linha é alterada (o trigger de imutabilidade da V6 não é acionado). Sem undo; rollback
-- manual descrito no README.

ALTER TABLE management_plans ALTER COLUMN sprinkler_rate_mm_h DROP NOT NULL;

ALTER TABLE management_plans
    ADD CONSTRAINT chk_management_plans_sprinkler_rate_required
        CHECK (sprinkler_rate_mm_h IS NOT NULL OR irrigation_system = 'CENTER_PIVOT');

ALTER TABLE daily_water_balance ALTER COLUMN sprinkler_rate_mm_h DROP NOT NULL;

ALTER TABLE daily_water_balance
    ADD CONSTRAINT chk_daily_water_balance_sprinkler_rate_required
        CHECK (sprinkler_rate_mm_h IS NOT NULL OR irrigation_system = 'CENTER_PIVOT');
