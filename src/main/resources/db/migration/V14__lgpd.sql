-- V14: LGPD mínima. Aceite de termos, consentimentos do cliente final, anonimização e trilha de auditoria.

-- ------------------------------------------------------------ anonimização
-- Cliente excluído a pedido não é apagado (financeiro e comissão precisam do histórico): nome, e-mail e
-- telefone são removidos e anonymized_at é preenchido. Só o cliente anonimizado pode ficar sem telefone.
ALTER TABLE customers
    ALTER COLUMN phone DROP NOT NULL,
    ADD COLUMN anonymized_at timestamptz,
    ADD CONSTRAINT customers_phone_or_anonymized_check CHECK (phone IS NOT NULL OR anonymized_at IS NOT NULL),
    ADD CONSTRAINT customers_anonymized_no_contact_check
        CHECK (anonymized_at IS NULL OR (phone IS NULL AND email IS NULL AND phone_verified_at IS NULL));

-- ------------------------------------------------------------------ termos
-- Uma linha por aceite: quem (usuário dono), quando e qual versão dos termos e da política.
CREATE TABLE terms_acceptances (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       uuid NOT NULL REFERENCES tenants(id),
    user_id         uuid NOT NULL REFERENCES users(id),
    terms_version   text NOT NULL CHECK (char_length(terms_version) BETWEEN 1 AND 40),
    privacy_version text NOT NULL CHECK (char_length(privacy_version) BETWEEN 1 AND 40),
    accepted_at     timestamptz NOT NULL DEFAULT now(),
    -- Também é o índice da checagem feita a cada requisição do dono.
    CONSTRAINT terms_acceptances_once_key UNIQUE (user_id, terms_version, privacy_version)
);
CREATE INDEX terms_acceptances_tenant_idx ON terms_acceptances (tenant_id, accepted_at DESC);

-- ----------------------------------------------------------- consentimentos
-- Histórico: revogar não apaga a linha, preenche revoked_at. Consentimento vigente = revoked_at nulo.
--   TRANSACTIONAL: necessário para agendar e receber confirmação/lembrete.
--   MARKETING: opcional; sem ele o cliente não é elegível para reativação.
--   granted_by / revoked_by: usuário da equipe que registrou (origem PANEL); nulo = o próprio cliente.
CREATE TABLE customer_consents (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id      uuid NOT NULL REFERENCES tenants(id),
    customer_id    uuid NOT NULL REFERENCES customers(id),
    type           text NOT NULL CHECK (type IN ('TRANSACTIONAL', 'MARKETING')),
    text_version   text NOT NULL CHECK (char_length(text_version) BETWEEN 1 AND 40),
    source         text NOT NULL CHECK (source IN ('LINK', 'WHATSAPP', 'PANEL')),
    granted_at     timestamptz NOT NULL DEFAULT now(),
    granted_by     uuid REFERENCES users(id),
    revoked_at     timestamptz,
    revoked_source text CHECK (revoked_source IN ('LINK', 'WHATSAPP', 'PANEL')),
    revoked_by     uuid REFERENCES users(id),
    CONSTRAINT customer_consents_revocation_check CHECK ((revoked_at IS NULL) = (revoked_source IS NULL)),
    CONSTRAINT customer_consents_revoked_by_check CHECK (revoked_by IS NULL OR revoked_at IS NOT NULL)
);
-- No máximo um consentimento vigente de cada tipo por cliente (e é o índice da lista de sumidos).
CREATE UNIQUE INDEX customer_consents_active_key ON customer_consents (customer_id, type)
    WHERE revoked_at IS NULL;
CREATE INDEX customer_consents_customer_idx ON customer_consents (tenant_id, customer_id, granted_at DESC);

-- Opt-out de reativação que já existe (V13) vale como revogação de marketing: como ninguém tem
-- consentimento registrado antes desta migration, não há linha para revogar aqui.

-- ---------------------------------------------------------------- auditoria
-- Quem fez o quê com dado pessoal. detail nunca leva nome, telefone ou e-mail: só versões, tipos e o
-- motivo livre informado pelo dono na exclusão.
CREATE TABLE audit_events (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id   uuid NOT NULL REFERENCES tenants(id),
    action      text NOT NULL CHECK (action IN ('TERMS_ACCEPTED', 'CONSENT_GRANTED', 'CONSENT_REVOKED',
                                                'CUSTOMER_EXPORTED', 'CUSTOMER_ANONYMIZED')),
    -- actor_id: usuário da equipe, ou o próprio cliente quando actor_role = 'CUSTOMER'.
    actor_id    uuid NOT NULL,
    actor_role  text NOT NULL CHECK (actor_role IN ('OWNER', 'MANAGER', 'PROFESSIONAL', 'CUSTOMER')),
    customer_id uuid REFERENCES customers(id),
    detail      text CHECK (char_length(detail) <= 600),
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX audit_events_tenant_idx ON audit_events (tenant_id, created_at DESC);
CREATE INDEX audit_events_customer_idx ON audit_events (tenant_id, customer_id, created_at DESC)
    WHERE customer_id IS NOT NULL;

-- Trilha de auditoria não se altera nem se apaga pela aplicação. O descarte por retenção é feito pelo
-- dono do banco, desligando este trigger na rotina de limpeza (ver docs/lgpd.md).
CREATE FUNCTION protect_audit_events() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'auditoria não pode ser alterada nem apagada';
END $$;

CREATE TRIGGER audit_events_protect
    BEFORE UPDATE OR DELETE ON audit_events
    FOR EACH ROW EXECUTE FUNCTION protect_audit_events();

-- ------------------------------------------------------ Row Level Security
DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['terms_acceptances', 'customer_consents', 'audit_events'] LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format(
            'CREATE POLICY tenant_isolation ON %I USING (tenant_id = NULLIF(current_setting(''app.tenant_id'', true), '''')::uuid)',
            t);
    END LOOP;
END $$;
