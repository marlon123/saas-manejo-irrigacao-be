-- ============================================================================
-- V16: proprietário dos dados de negócio (spec spring-security-session-authentication, Req 3.2 a 3.4)
--
-- areas, crops e soil_profiles são entidades independentes e passam a ter owner_id (a conta dona).
-- Os demais recursos herdam o proprietário pela área (planos, dados climáticos, irrigação manual,
-- balanços e recomendações) e os estágios de cultura pela cultura. O proprietário vem sempre da sessão.
--
-- A coluna nasce NOT NULL, sem adoção de registros antigos (decisão de 27/12/2026: os dados existentes
-- são fictícios e só existem em bancos locais). Um banco local com linhas nessas tabelas faz esta migração
-- falhar: recrie o banco (docker compose down -v) antes de subir. Nenhuma restrição de unicidade global de
-- nome existe nessas tabelas, então nenhuma precisa virar (owner_id, nome).
--
-- Rollback manual (sem undo, como nas migrações anteriores):
--   ALTER TABLE areas DROP COLUMN owner_id;
--   ALTER TABLE crops DROP COLUMN owner_id;
--   ALTER TABLE soil_profiles DROP COLUMN owner_id;
--   DELETE FROM flyway_schema_history WHERE version = '16';
-- (as FKs e os índices saem junto com as colunas)
-- ============================================================================

-- ADD COLUMN IF NOT EXISTS + SET NOT NULL tem o mesmo efeito de ADD COLUMN ... NOT NULL: com linhas existentes e sem owner_id,
-- o SET NOT NULL falha. A forma em dois passos deixa um teste preparar a coluna antes (veja LegacyBalanceBeforeV8ApiIntegrationTest).
ALTER TABLE areas ADD COLUMN IF NOT EXISTS owner_id UUID;
ALTER TABLE areas ALTER COLUMN owner_id SET NOT NULL;
ALTER TABLE areas ADD CONSTRAINT fk_areas_owner FOREIGN KEY (owner_id) REFERENCES accounts (id) ON DELETE RESTRICT;
CREATE INDEX idx_areas_owner_id ON areas (owner_id);

ALTER TABLE crops ADD COLUMN IF NOT EXISTS owner_id UUID;
ALTER TABLE crops ALTER COLUMN owner_id SET NOT NULL;
ALTER TABLE crops ADD CONSTRAINT fk_crops_owner FOREIGN KEY (owner_id) REFERENCES accounts (id) ON DELETE RESTRICT;
CREATE INDEX idx_crops_owner_id ON crops (owner_id);

ALTER TABLE soil_profiles ADD COLUMN IF NOT EXISTS owner_id UUID;
ALTER TABLE soil_profiles ALTER COLUMN owner_id SET NOT NULL;
ALTER TABLE soil_profiles ADD CONSTRAINT fk_soil_profiles_owner FOREIGN KEY (owner_id) REFERENCES accounts (id) ON DELETE RESTRICT;
CREATE INDEX idx_soil_profiles_owner_id ON soil_profiles (owner_id);
