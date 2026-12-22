-- V3: suporte ao MVP completo (contato do estabelecimento, horário de funcionamento, bot de WhatsApp,
-- códigos de verificação ligados ao agendamento, mensagens e leitura de notificações, jobs).

ALTER TABLE tenants ADD COLUMN address text, ADD COLUMN phone text;
ALTER TABLE users ADD COLUMN phone text;

-- O bot de WhatsApp só conhece o celular do cliente, então o e-mail passa a ser opcional.
ALTER TABLE customers ALTER COLUMN email DROP NOT NULL;

ALTER TABLE notifications ADD COLUMN message text, ADD COLUMN read_at timestamptz;

ALTER TABLE verification_codes
    ADD COLUMN appointment_id uuid REFERENCES appointments(id) ON DELETE CASCADE,
    ADD COLUMN purpose text NOT NULL DEFAULT 'BOOKING' CHECK (purpose IN ('BOOKING', 'ACCESS'));
CREATE INDEX verification_codes_appointment_idx ON verification_codes (appointment_id);

-- Horário de funcionamento: serve de vitrine (página pública e bot). A disponibilidade real é a do profissional.
CREATE TABLE business_hours (
    id        uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL REFERENCES tenants(id),
    weekday   smallint NOT NULL CHECK (weekday BETWEEN 0 AND 6),
    open_min  integer NOT NULL CHECK (open_min BETWEEN 0 AND 1439),
    close_min integer NOT NULL CHECK (close_min BETWEEN 1 AND 1440),
    CHECK (close_min > open_min)
);
CREATE INDEX business_hours_tenant_idx ON business_hours (tenant_id);

-- Estado da conversa do bot, por cliente (celular). Os dados ficam em texto simples chave=valor.
CREATE TABLE bot_sessions (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id  uuid NOT NULL REFERENCES tenants(id),
    phone      text NOT NULL,
    state      text NOT NULL DEFAULT 'MENU',
    data       text NOT NULL DEFAULT '',
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, phone)
);

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['business_hours', 'bot_sessions'] LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format(
            'CREATE POLICY tenant_isolation ON %I USING (tenant_id = NULLIF(current_setting(''app.tenant_id'', true), '''')::uuid)',
            t);
    END LOOP;
END $$;

-- Os jobs em segundo plano precisam percorrer todos os estabelecimentos.
CREATE FUNCTION list_tenant_ids() RETURNS SETOF uuid
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public
AS $$ SELECT id FROM tenants $$;

REVOKE ALL ON FUNCTION list_tenant_ids() FROM PUBLIC;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'agenda_app') THEN
        GRANT SELECT, INSERT, UPDATE, DELETE ON business_hours, bot_sessions TO agenda_app;
        GRANT EXECUTE ON FUNCTION list_tenant_ids() TO agenda_app;
    END IF;
END $$;
