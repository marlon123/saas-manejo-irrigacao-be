-- ============================================================================
-- V14: contas e solicitações de acesso (spec spring-security-session-authentication, Req 2)
--
-- accounts: uma linha por solicitação/conta. O nome de usuário é único globalmente, inclusive
-- de contas rejeitadas, para nunca ser reutilizado. O email é único só entre solicitações
-- pendentes e contas aprovadas (índice parcial): uma solicitação rejeitada libera o email.
-- password_hash é nulo quando a solicitação é rejeitada (o hash é descartado).
--
-- Rollback manual (sem undo, como nas migrações anteriores):
--   DROP TABLE account_roles; DROP TABLE accounts;
--   DELETE FROM flyway_schema_history WHERE version = '14';
-- ============================================================================

CREATE TABLE accounts (
    id               UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    full_name        VARCHAR(150)  NOT NULL,
    email            VARCHAR(254)  NOT NULL,
    phone            VARCHAR(11)   NOT NULL,
    gender           VARCHAR(10)   NOT NULL,
    username         VARCHAR(255)  NOT NULL,
    password_hash    VARCHAR(255)  NULL,
    status           VARCHAR(10)   NOT NULL,
    decided_at       TIMESTAMP     NULL,
    decided_by       UUID          NULL,
    rejection_reason VARCHAR(500)  NULL,
    created_at       TIMESTAMP     NOT NULL DEFAULT (now() AT TIME ZONE 'UTC'),
    updated_at       TIMESTAMP     NOT NULL DEFAULT (now() AT TIME ZONE 'UTC'),

    CONSTRAINT uk_accounts_username UNIQUE (username),
    CONSTRAINT fk_accounts_decided_by FOREIGN KEY (decided_by) REFERENCES accounts (id) ON DELETE RESTRICT,
    CONSTRAINT chk_accounts_gender CHECK (gender IN ('MALE', 'FEMALE')),
    CONSTRAINT chk_accounts_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    CONSTRAINT chk_accounts_username_format CHECK (username ~ '^[a-z0-9]+([._][a-z0-9]+)*$'),
    CONSTRAINT chk_accounts_email_lowercase CHECK (email = lower(email)),
    CONSTRAINT chk_accounts_phone_digits CHECK (phone ~ '^[0-9]{10,11}$'),
    CONSTRAINT chk_accounts_password_hash CHECK (
        (status = 'REJECTED' AND password_hash IS NULL)
        OR (status <> 'REJECTED' AND password_hash IS NOT NULL)),
    CONSTRAINT chk_accounts_decision CHECK (
        (status = 'PENDING' AND decided_at IS NULL AND decided_by IS NULL)
        OR (status <> 'PENDING' AND decided_at IS NOT NULL))
);

CREATE UNIQUE INDEX uq_accounts_active_email
    ON accounts (email)
    WHERE status IN ('PENDING', 'APPROVED');

CREATE TABLE account_roles (
    account_id UUID        NOT NULL,
    role       VARCHAR(10) NOT NULL,

    CONSTRAINT pk_account_roles PRIMARY KEY (account_id, role),
    CONSTRAINT fk_account_roles_account FOREIGN KEY (account_id) REFERENCES accounts (id) ON DELETE CASCADE,
    CONSTRAINT chk_account_roles_role CHECK (role IN ('USER', 'ADMIN'))
);

CREATE TRIGGER trg_accounts_updated_at
    BEFORE UPDATE ON accounts
    FOR EACH ROW
    WHEN (OLD.* IS DISTINCT FROM NEW.*)
    EXECUTE FUNCTION set_updated_at();
