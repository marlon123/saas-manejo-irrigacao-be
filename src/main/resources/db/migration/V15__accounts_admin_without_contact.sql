-- ============================================================================
-- V15: telefone e sexo opcionais em accounts (spec spring-security-session-authentication, Req 6.1)
--
-- O primeiro administrador (agrofluxo_adm) é criado na inicialização só com email e senha,
-- sem telefone nem sexo. O domínio continua exigindo os dois nas solicitações de acesso
-- (só contas com o papel ADMIN podem ficar sem eles). Os CHECKs de formato da V14 seguem
-- valendo para valores preenchidos.
--
-- Rollback manual (sem undo, como nas migrações anteriores; exige que nenhuma conta tenha
-- telefone ou sexo nulos):
--   ALTER TABLE accounts ALTER COLUMN phone SET NOT NULL, ALTER COLUMN gender SET NOT NULL;
--   DELETE FROM flyway_schema_history WHERE version = '15';
-- ============================================================================

ALTER TABLE accounts
    ALTER COLUMN phone DROP NOT NULL,
    ALTER COLUMN gender DROP NOT NULL;
