-- V5: tokens de recuperação de senha para OWNER e PROFESSIONAL.
CREATE TABLE password_reset_tokens (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id  uuid NOT NULL REFERENCES tenants(id),
    user_id    uuid NOT NULL REFERENCES users(id),
    token_hash text NOT NULL UNIQUE,
    expires_at timestamptz NOT NULL,
    used_at    timestamptz,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX password_reset_tokens_hash_idx ON password_reset_tokens (token_hash);

ALTER TABLE password_reset_tokens ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON password_reset_tokens
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

-- Necessário para buscar o token sem TenantContext (antes de saber o tenant).
CREATE FUNCTION find_reset_token(p_hash text)
RETURNS TABLE (user_id uuid, tenant_id uuid, expires_at timestamptz, used_at timestamptz)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public
AS $$ SELECT user_id, tenant_id, expires_at, used_at FROM password_reset_tokens WHERE token_hash = p_hash $$;

REVOKE ALL ON FUNCTION find_reset_token(text) FROM PUBLIC;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'agenda_app') THEN
        GRANT SELECT, INSERT, UPDATE ON password_reset_tokens TO agenda_app;
        GRANT EXECUTE ON FUNCTION find_reset_token(text) TO agenda_app;
    END IF;
END $$;
