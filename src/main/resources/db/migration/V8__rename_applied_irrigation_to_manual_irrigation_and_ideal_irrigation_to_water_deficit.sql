-- ============================================================================
-- V8: renomeacao IR para IM (Irrigacao Manual) e I para DH (Deficit Hidrico)
--
-- So RENAME (DDL de catalogo). Nenhuma linha e lida, reescrita nem removida, e nenhuma funcao
-- ou trigger e recriado. As funcoes reject_daily_water_balance_update(),
-- reject_daily_water_balance_delete() (V6) e set_updated_at() (V3) nao citam as colunas
-- renomeadas pelo nome: comparam to_jsonb(OLD) com to_jsonb(NEW), que usam as chaves da propria
-- linha. Por isso a imutabilidade do balanco continua valendo sem alteracao.
--
-- Esta migracao so pode ser entregue junto com o codigo renomeado (ddl-auto: validate).
-- Reversao manual: o conjunto inverso destes RENAME, sem perda de dados.
--
-- Nenhuma constraint de daily_water_balance recebe 'manual_irrigation' no nome (o
-- ForeignKeyViolationTranslator verifica esse trecho antes de 'water_balance').
-- ============================================================================

-- (a) Entrada: IR vira IM
ALTER TABLE applied_irrigation RENAME TO manual_irrigation;
ALTER TABLE manual_irrigation RENAME COLUMN applied_irrigation_mm TO manual_irrigation_mm;
ALTER TABLE manual_irrigation RENAME COLUMN irrigation_date TO manual_irrigation_date;

-- RENAME CONSTRAINT de PK e UNIQUE renomeia tambem o indice de apoio.
ALTER TABLE manual_irrigation RENAME CONSTRAINT applied_irrigation_pkey TO manual_irrigation_pkey;
ALTER TABLE manual_irrigation RENAME CONSTRAINT fk_applied_irrigation_area TO fk_manual_irrigation_area;
ALTER TABLE manual_irrigation RENAME CONSTRAINT uq_applied_irrigation_area_date TO uq_manual_irrigation_area_date;
ALTER TABLE manual_irrigation RENAME CONSTRAINT chk_applied_irrigation_mm TO chk_manual_irrigation_mm;
ALTER TRIGGER trg_applied_irrigation_updated_at ON manual_irrigation RENAME TO trg_manual_irrigation_updated_at;

-- (b) Snapshot imutavel: IM e DH em daily_water_balance (nenhum CHECK ou indice cita essas colunas)
ALTER TABLE daily_water_balance RENAME COLUMN applied_irrigation_mm TO manual_irrigation_mm;
ALTER TABLE daily_water_balance RENAME COLUMN ideal_irrigation_mm TO water_deficit_mm;
