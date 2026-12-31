-- V15: fonte da agenda do profissional e conexão WhatsApp por estabelecimento (Meta Embedded Signup).

-- ------------------------------------------------------ fonte da agenda
-- Declaração explícita de que o profissional usa somente a agenda interna. Histórico: revogar não apaga
-- a linha, preenche revoked_*. Declaração vigente = revoked_at nulo. Google Agenda conectado
-- (integration_tokens) prevalece e revoga a declaração vigente com o motivo GOOGLE_CONNECTED.
-- Nenhuma linha é criada para profissionais que já existem: sem Google e sem declaração, eles ficam
-- inelegíveis no link público, no rodízio e no bot até alguém escolher. Nada é apagado.
CREATE TABLE professional_agenda_declarations (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       uuid NOT NULL REFERENCES tenants(id),
    professional_id uuid NOT NULL REFERENCES professionals(id),
    declared_by     uuid NOT NULL REFERENCES users(id),
    declared_at     timestamptz NOT NULL DEFAULT now(),
    revoked_by      uuid REFERENCES users(id),
    revoked_at      timestamptz,
    revoked_reason  text CHECK (revoked_reason IN ('REVOKED', 'GOOGLE_CONNECTED')),
    CONSTRAINT professional_agenda_declarations_revocation_check
        CHECK ((revoked_at IS NULL) = (revoked_by IS NULL) AND (revoked_at IS NULL) = (revoked_reason IS NULL))
);
CREATE UNIQUE INDEX professional_agenda_declarations_active_key
    ON professional_agenda_declarations (professional_id) WHERE revoked_at IS NULL;
CREATE INDEX professional_agenda_declarations_history_idx
    ON professional_agenda_declarations (tenant_id, professional_id, declared_at DESC);

-- --------------------------------------------------- conexão WhatsApp
-- Uma conexão por estabelecimento. access_token_enc e registration_pin_enc ficam cifrados (AES-GCM, chave
-- só no ambiente) e são apagados ao desconectar. last_error guarda só mensagem já sem segredo.
CREATE TABLE whatsapp_connections (
    tenant_id            uuid PRIMARY KEY REFERENCES tenants(id),
    status               text NOT NULL CHECK (status IN ('CONNECTED', 'ERROR', 'DISCONNECTED')),
    simulated            boolean NOT NULL DEFAULT false,
    waba_id              text,
    phone_number_id      text,
    display_phone_number text,
    business_id          text,
    access_token_enc     text,
    registration_pin_enc text,
    scopes               text,
    phone_registered_at  timestamptz,
    connected_by         uuid REFERENCES users(id),
    connected_at         timestamptz,
    disconnected_at      timestamptz,
    last_error           text CHECK (char_length(last_error) <= 300),
    created_at           timestamptz NOT NULL DEFAULT now(),
    updated_at           timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT whatsapp_connections_connected_check CHECK (status <> 'CONNECTED'
        OR (waba_id IS NOT NULL AND phone_number_id IS NOT NULL AND (simulated OR access_token_enc IS NOT NULL))),
    CONSTRAINT whatsapp_connections_disconnected_check CHECK (status <> 'DISCONNECTED'
        OR (access_token_enc IS NULL AND registration_pin_enc IS NULL))
);
-- O mesmo número não fica ativo em dois estabelecimentos: é por ele que o webhook acha o estabelecimento.
CREATE UNIQUE INDEX whatsapp_connections_phone_key ON whatsapp_connections (phone_number_id)
    WHERE status = 'CONNECTED';

-- Situação de cada template necessário na WABA do estabelecimento (status vem da Meta: APPROVED, PENDING,
-- REJECTED...; ERROR = a criação falhou; SIMULATED = modo simulado).
CREATE TABLE whatsapp_templates (
    id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id        uuid NOT NULL REFERENCES tenants(id),
    template_key     text NOT NULL,
    name             text NOT NULL,
    language         text NOT NULL,
    category         text NOT NULL,
    status           text NOT NULL,
    meta_template_id text,
    last_error       text CHECK (char_length(last_error) <= 300),
    checked_at       timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT whatsapp_templates_key UNIQUE (tenant_id, template_key)
);

-- O webhook passa a achar o estabelecimento pela conexão ativa, não mais por tenants.whatsapp_phone_id.
-- A coluna antiga fica como está (legado, não é mais lida nem gravada): quem a preencheu à mão precisa
-- conectar o WhatsApp pelo Embedded Signup para voltar a ficar pronto.
CREATE OR REPLACE FUNCTION resolve_tenant_by_whatsapp(p_phone_id text) RETURNS uuid
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public
AS $$ SELECT tenant_id FROM whatsapp_connections WHERE phone_number_id = p_phone_id AND status = 'CONNECTED' $$;

-- ------------------------------------------------------ Row Level Security
DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['professional_agenda_declarations', 'whatsapp_connections', 'whatsapp_templates'] LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format(
            'CREATE POLICY tenant_isolation ON %I USING (tenant_id = NULLIF(current_setting(''app.tenant_id'', true), '''')::uuid)',
            t);
    END LOOP;
END $$;
