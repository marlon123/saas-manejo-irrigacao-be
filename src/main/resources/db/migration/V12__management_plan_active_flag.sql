-- V12: plano ativo definido por flag (spec water-balance-plan-chain-independence).
--
-- - management_plans.active (BOOLEAN NOT NULL): só a flag define se o plano está ativo.
-- - management_plans.end_date passa a ser obrigatória. Planos em aberto recebem o último dia com balanço
--   corrente do plano ou, sem balanço, o próprio start_date.
-- - Todos os planos existentes ficam inativos (active = false). Até alguém ativar um plano, o cálculo de
--   balanços da área responde 422.
-- - Um único plano ativo por área, garantido por índice único parcial (substitui o índice de "end_date IS NULL").
-- - Períodos de planos da mesma área podem se sobrepor: nenhuma restrição de sobreposição no banco.
-- Nenhum balanço gravado é alterado. Sem undo; rollback manual descrito no README.

DROP INDEX uq_management_plans_active_area;

ALTER TABLE management_plans ADD COLUMN active BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE management_plans p
   SET end_date = COALESCE(
           (SELECT MAX(b.balance_date)
              FROM daily_water_balance b
             WHERE b.management_plan_id = p.id
               AND b.is_current),
           p.start_date)
 WHERE p.end_date IS NULL;

ALTER TABLE management_plans ALTER COLUMN end_date SET NOT NULL;

ALTER TABLE management_plans DROP CONSTRAINT chk_management_plans_dates;
ALTER TABLE management_plans
    ADD CONSTRAINT chk_management_plans_dates CHECK (end_date >= start_date);

-- A aplicação sempre informa a flag; sem valor padrão para que o esquecimento falhe em vez de gravar "inativo".
ALTER TABLE management_plans ALTER COLUMN active DROP DEFAULT;

CREATE UNIQUE INDEX uq_management_plan_one_active_per_area
    ON management_plans (area_id)
    WHERE active;
