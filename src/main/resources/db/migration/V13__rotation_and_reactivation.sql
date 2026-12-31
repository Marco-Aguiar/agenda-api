-- V13: rodízio justo (cliente sem profissional preferido) e reativação de clientes sumidos.

-- ------------------------------------------------------------------ rodízio
-- via_rotation: o cliente não escolheu profissional e o sistema escolheu pela fila.
-- rotation_counted_at: quando esse agendamento, já confirmado, avançou o contador (uma única vez).
-- Cancelar ou remarcar depois não limpa esses campos: a vez não é devolvida.
ALTER TABLE appointments
    ADD COLUMN via_rotation boolean NOT NULL DEFAULT false,
    ADD COLUMN rotation_counted_at timestamptz,
    ADD CONSTRAINT appointments_rotation_counted_check CHECK (rotation_counted_at IS NULL OR via_rotation);

-- Uma linha por profissional. A posição na fila é entry_credit + turns (menor primeiro) e, no empate,
-- quem está há mais tempo sem receber (last_turn_at mais antigo; nulo = nunca recebeu).
--   turns        = agendamentos confirmados via rodízio; confere com count(*) de appointments com
--                  rotation_counted_at preenchido para o profissional (auditoria).
--   entry_credit = crédito recebido ao entrar ou voltar à fila, para começar no nível de quem menos
--                  recebeu em vez de zerado (o que o faria furar a fila até alcançar os demais).
CREATE TABLE rotation_queue (
    professional_id uuid PRIMARY KEY REFERENCES professionals(id),
    tenant_id       uuid NOT NULL REFERENCES tenants(id),
    turns           integer NOT NULL DEFAULT 0 CHECK (turns >= 0),
    entry_credit    integer NOT NULL DEFAULT 0 CHECK (entry_credit >= 0),
    last_turn_at    timestamptz,
    entered_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX rotation_queue_tenant_idx ON rotation_queue (tenant_id, professional_id);

-- Quem já existe entra zerado, todos no mesmo nível.
INSERT INTO rotation_queue (professional_id, tenant_id) SELECT id, tenant_id FROM professionals;

-- Reservas de rodízio ainda não confirmadas contam como "vez provisória" na hora de escolher.
CREATE INDEX appointments_rotation_holds_idx ON appointments (tenant_id, professional_id)
    WHERE via_rotation AND status = 'HOLD';
-- Auditoria do contador.
CREATE INDEX appointments_rotation_counted_idx ON appointments (tenant_id, professional_id)
    WHERE rotation_counted_at IS NOT NULL;

ALTER TABLE rotation_queue ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON rotation_queue
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

-- --------------------------------------------------------------- reativação
-- Cliente que pediu para não ser chamado: nunca mais aparece na lista de sumidos.
ALTER TABLE customers
    ADD COLUMN reactivation_opt_out_at timestamptz,
    ADD COLUMN reactivation_opt_out_by uuid REFERENCES users(id),
    ADD CONSTRAINT customers_reactivation_opt_out_check
        CHECK ((reactivation_opt_out_at IS NULL) = (reactivation_opt_out_by IS NULL));

-- Cada contato manual de reativação, com quem fez e quando.
CREATE TABLE reactivation_contacts (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id    uuid NOT NULL REFERENCES tenants(id),
    customer_id  uuid NOT NULL REFERENCES customers(id),
    contacted_by uuid NOT NULL REFERENCES users(id),
    contacted_at timestamptz NOT NULL DEFAULT now(),
    note         text CHECK (char_length(note) <= 500)
);
CREATE INDEX reactivation_contacts_customer_idx ON reactivation_contacts (tenant_id, customer_id, contacted_at DESC);

ALTER TABLE reactivation_contacts ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON reactivation_contacts
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

-- Última visita concluída por cliente (busca de sumidos) e "tem agendamento futuro confirmado?".
CREATE INDEX appointments_last_completed_idx ON appointments (tenant_id, customer_id, start_at DESC)
    WHERE status = 'COMPLETED';
CREATE INDEX appointments_upcoming_confirmed_idx ON appointments (tenant_id, customer_id, start_at)
    WHERE status = 'CONFIRMED';
