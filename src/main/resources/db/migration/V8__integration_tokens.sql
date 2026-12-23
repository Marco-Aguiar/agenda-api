-- V8: tokens OAuth por profissional/provedor (Google Calendar, etc.)
-- Um profissional pode ter um token por provedor; revogação limpa a linha.

CREATE TABLE integration_tokens (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       UUID        NOT NULL REFERENCES tenants(id),
    professional_id UUID        NOT NULL REFERENCES professionals(id),
    provider        TEXT        NOT NULL,  -- 'google_calendar'
    access_token    TEXT        NOT NULL,
    refresh_token   TEXT,
    expires_at      TIMESTAMPTZ,
    scope           TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (professional_id, provider)
);

ALTER TABLE integration_tokens ENABLE ROW LEVEL SECURITY;

CREATE POLICY integration_tokens_tenant ON integration_tokens
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

GRANT SELECT, INSERT, UPDATE, DELETE ON integration_tokens TO agenda_app;
