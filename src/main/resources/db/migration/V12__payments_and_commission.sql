-- V12: veio/pagou, comissão e financeiro.

-- Percentual do profissional sobre o valor pago (o resto é da casa). 0 até o dono configurar.
ALTER TABLE professionals
    ADD COLUMN commission_percent numeric(5,2) NOT NULL DEFAULT 0
        CONSTRAINT professionals_commission_percent_check CHECK (commission_percent BETWEEN 0 AND 100);

-- Um agendamento COMPLETED sem linha vigente aqui está "pendente de confirmação" (inclusive os
-- concluídos automaticamente e os anteriores a esta migration): nenhum pagamento é inventado.
-- Corrigir um pagamento NÃO altera a linha: a vigente recebe superseded_at e entra uma nova.
-- Assim o histórico fica completo, com quem registrou e quando.
CREATE TABLE appointment_payments (
    id                 uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id          uuid NOT NULL REFERENCES tenants(id),
    appointment_id     uuid NOT NULL REFERENCES appointments(id),
    -- Cópias do agendamento, para o relatório e a ficha do cliente não precisarem de join.
    professional_id    uuid NOT NULL REFERENCES professionals(id),
    customer_id        uuid NOT NULL REFERENCES customers(id),
    service_at         timestamptz NOT NULL,
    paid_cents         integer NOT NULL CHECK (paid_cents >= 0),
    method             text NOT NULL CHECK (method IN ('CASH', 'PIX', 'CREDIT_CARD', 'DEBIT_CARD', 'OTHER')),
    -- Snapshot da comissão no momento da confirmação: mudar o percentual do profissional não mexe aqui.
    commission_percent numeric(5,2) NOT NULL CHECK (commission_percent BETWEEN 0 AND 100),
    professional_cents integer NOT NULL CHECK (professional_cents >= 0),
    house_cents        integer NOT NULL CHECK (house_cents >= 0),
    recorded_by        uuid NOT NULL REFERENCES users(id),
    recorded_at        timestamptz NOT NULL DEFAULT now(),
    superseded_at      timestamptz,
    CONSTRAINT appointment_payments_split_check CHECK (professional_cents + house_cents = paid_cents)
);

-- No máximo um pagamento vigente por agendamento.
CREATE UNIQUE INDEX appointment_payments_current_key ON appointment_payments (appointment_id)
    WHERE superseded_at IS NULL;
-- Relatório por período (com ou sem filtro de profissional) e ficha do cliente.
CREATE INDEX appointment_payments_report_idx ON appointment_payments (tenant_id, service_at)
    WHERE superseded_at IS NULL;
CREATE INDEX appointment_payments_professional_idx ON appointment_payments (tenant_id, professional_id, service_at)
    WHERE superseded_at IS NULL;
CREATE INDEX appointment_payments_customer_idx ON appointment_payments (tenant_id, customer_id)
    WHERE superseded_at IS NULL;
-- Histórico do cliente, do mais recente para o mais antigo.
CREATE INDEX appointments_customer_history_idx ON appointments (tenant_id, customer_id, start_at DESC);

ALTER TABLE appointment_payments ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON appointment_payments
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

-- Histórico financeiro não se apaga nem se reescreve: a única alteração aceita é marcar a linha
-- vigente como substituída.
CREATE FUNCTION protect_payment_history() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'pagamentos não podem ser apagados';
    END IF;
    IF OLD.superseded_at IS NOT NULL OR NEW.superseded_at IS NULL
       OR (to_jsonb(NEW) - 'superseded_at') <> (to_jsonb(OLD) - 'superseded_at') THEN
        RAISE EXCEPTION 'pagamentos não podem ser alterados, só substituídos';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER appointment_payments_protect_history
    BEFORE UPDATE OR DELETE ON appointment_payments
    FOR EACH ROW EXECUTE FUNCTION protect_payment_history();
