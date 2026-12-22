-- V1: esquema inicial do MVP de agenda (barbearias, cabelo, manicure/pedicure).
-- Convenções: PK uuid, datas em timestamptz (UTC), status/role/kind em text + CHECK.
-- Isolamento por estabelecimento: RLS usando a variável de sessão app.tenant_id.

CREATE EXTENSION IF NOT EXISTS btree_gist;

-- ---------------------------------------------------------------- tenants
CREATE TABLE tenants (
    id                    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    slug                  text NOT NULL UNIQUE
                          CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$' AND length(slug) BETWEEN 3 AND 60),
    name                  text NOT NULL,
    timezone              text NOT NULL DEFAULT 'America/Sao_Paulo',
    logo_url              text,
    primary_color         text CHECK (primary_color ~ '^#[0-9A-Fa-f]{6}$'),
    secondary_color       text CHECK (secondary_color ~ '^#[0-9A-Fa-f]{6}$'),
    whatsapp_phone_id     text UNIQUE,
    min_cancel_notice_min integer NOT NULL DEFAULT 120 CHECK (min_cancel_notice_min >= 0),
    auto_complete_hours   integer NOT NULL DEFAULT 12 CHECK (auto_complete_hours > 0),
    trial_ends_at         timestamptz,
    created_at            timestamptz NOT NULL DEFAULT now()
);

-- ------------------------------------------------------------------ users
-- Um usuário tem um único papel. Autônomo = dois usuários (OWNER e PROFESSIONAL), com e-mails distintos.
CREATE TABLE users (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     uuid NOT NULL REFERENCES tenants(id),
    role          text NOT NULL CHECK (role IN ('OWNER', 'PROFESSIONAL')),
    name          text NOT NULL,
    email         text NOT NULL,
    password_hash text NOT NULL,
    active        boolean NOT NULL DEFAULT true,
    created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX users_email_key ON users (lower(email));
CREATE INDEX users_tenant_idx ON users (tenant_id);

CREATE TABLE professionals (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id    uuid NOT NULL REFERENCES tenants(id),
    user_id      uuid NOT NULL UNIQUE REFERENCES users(id),
    display_name text NOT NULL,
    buffer_min   integer NOT NULL DEFAULT 0 CHECK (buffer_min >= 0),
    active       boolean NOT NULL DEFAULT true,
    created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX professionals_tenant_idx ON professionals (tenant_id);

-- --------------------------------------------------------------- services
-- shortcut: tenant_id das tabelas filhas não é validado contra o do pai; a API garante, RLS isola.
CREATE TABLE services (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id  uuid NOT NULL REFERENCES tenants(id),
    name       text NOT NULL,
    kind       text NOT NULL DEFAULT 'SERVICE' CHECK (kind IN ('SERVICE', 'COMBO')),
    active     boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, name)
);

CREATE TABLE combo_items (
    tenant_id  uuid NOT NULL REFERENCES tenants(id),
    combo_id   uuid NOT NULL REFERENCES services(id) ON DELETE CASCADE,
    service_id uuid NOT NULL REFERENCES services(id),
    PRIMARY KEY (combo_id, service_id),
    CHECK (combo_id <> service_id)
);

-- Duração e preço de cada serviço ou combo variam por profissional.
CREATE TABLE professional_services (
    tenant_id       uuid NOT NULL REFERENCES tenants(id),
    professional_id uuid NOT NULL REFERENCES professionals(id) ON DELETE CASCADE,
    service_id      uuid NOT NULL REFERENCES services(id),
    duration_min    integer NOT NULL CHECK (duration_min > 0),
    price_cents     integer NOT NULL CHECK (price_cents >= 0),
    active          boolean NOT NULL DEFAULT true,
    PRIMARY KEY (professional_id, service_id)
);

-- ----------------------------------------------------------- disponibilidade
-- weekday: 0 = domingo ... 6 = sábado. Horários em minutos desde 00:00, no fuso do estabelecimento.
CREATE TABLE work_windows (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       uuid NOT NULL REFERENCES tenants(id),
    professional_id uuid NOT NULL REFERENCES professionals(id) ON DELETE CASCADE,
    weekday         smallint NOT NULL CHECK (weekday BETWEEN 0 AND 6),
    start_min       integer NOT NULL CHECK (start_min BETWEEN 0 AND 1439),
    end_min         integer NOT NULL CHECK (end_min BETWEEN 1 AND 1440),
    CHECK (end_min > start_min),
    EXCLUDE USING gist (professional_id WITH =, weekday WITH =, int4range(start_min, end_min) WITH &&)
);

-- OFF = folga (dia inteiro se start_min/end_min forem nulos); WORK = trabalha num dia fora do padrão (feriado).
CREATE TABLE schedule_exceptions (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       uuid NOT NULL REFERENCES tenants(id),
    professional_id uuid NOT NULL REFERENCES professionals(id) ON DELETE CASCADE,
    day             date NOT NULL,
    kind            text NOT NULL CHECK (kind IN ('OFF', 'WORK')),
    start_min       integer,
    end_min         integer,
    CHECK ((start_min IS NULL) = (end_min IS NULL)),
    CHECK (start_min IS NULL OR (start_min >= 0 AND end_min <= 1440 AND end_min > start_min))
);
CREATE INDEX schedule_exceptions_prof_day_idx ON schedule_exceptions (professional_id, day);

-- --------------------------------------------------------------- customers
CREATE TABLE customers (
    id                uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id         uuid NOT NULL REFERENCES tenants(id),
    name              text NOT NULL,
    email             text NOT NULL,
    phone             text NOT NULL CHECK (phone ~ '^\+[1-9][0-9]{7,14}$'),
    phone_verified_at timestamptz,
    absence_count     integer NOT NULL DEFAULT 0 CHECK (absence_count >= 0),
    created_at        timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, phone)
);

-- Histórico de bloqueios. Bloqueio ativo = registro com unblocked_at nulo.
CREATE TABLE customer_blocks (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id    uuid NOT NULL REFERENCES tenants(id),
    customer_id  uuid NOT NULL REFERENCES customers(id),
    blocked_by   uuid NOT NULL REFERENCES users(id),
    blocked_at   timestamptz NOT NULL DEFAULT now(),
    unblocked_by uuid REFERENCES users(id),
    unblocked_at timestamptz,
    CHECK ((unblocked_at IS NULL) = (unblocked_by IS NULL))
);
CREATE UNIQUE INDEX customer_blocks_one_active_idx ON customer_blocks (customer_id) WHERE unblocked_at IS NULL;

-- ------------------------------------------------------------ appointments
-- end_at = início + duração do serviço + buffer_min do profissional, então a constraint
-- de sobreposição também garante o intervalo entre atendimentos.
-- Remarcação: o agendamento antigo vira RESCHEDULED e o novo aponta para ele em rescheduled_from.
CREATE TABLE appointments (
    id                uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id         uuid NOT NULL REFERENCES tenants(id),
    customer_id       uuid NOT NULL REFERENCES customers(id),
    professional_id   uuid NOT NULL REFERENCES professionals(id),
    service_id        uuid NOT NULL REFERENCES services(id),
    start_at          timestamptz NOT NULL,
    end_at            timestamptz NOT NULL,
    period            tstzrange GENERATED ALWAYS AS (tstzrange(start_at, end_at, '[)')) STORED,
    status            text NOT NULL
                      CHECK (status IN ('HOLD', 'CONFIRMED', 'COMPLETED', 'NO_SHOW', 'CANCELLED', 'RESCHEDULED')),
    source            text NOT NULL CHECK (source IN ('LINK', 'WHATSAPP')),
    duration_min      integer NOT NULL CHECK (duration_min > 0),
    price_cents       integer NOT NULL CHECK (price_cents >= 0),
    hold_expires_at   timestamptz,
    counts_as_absence boolean NOT NULL DEFAULT false,
    rescheduled_from  uuid REFERENCES appointments(id),
    cancelled_at      timestamptz,
    created_at        timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now(),
    CHECK (end_at > start_at),
    CHECK ((status = 'HOLD') = (hold_expires_at IS NOT NULL)),
    CONSTRAINT appointments_no_overlap
        EXCLUDE USING gist (professional_id WITH =, period WITH &&)
        WHERE (status IN ('HOLD', 'CONFIRMED'))
);
CREATE INDEX appointments_prof_start_idx ON appointments (tenant_id, professional_id, start_at);
CREATE INDEX appointments_customer_idx ON appointments (customer_id, start_at);
CREATE INDEX appointments_active_by_customer_idx ON appointments (customer_id) WHERE status IN ('HOLD', 'CONFIRMED');
CREATE INDEX appointments_expired_holds_idx ON appointments (hold_expires_at) WHERE status = 'HOLD';

-- Impede folga (OFF) em período com agendamentos ativos do profissional.
CREATE FUNCTION block_off_with_appointments() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    tz  text;
    rng tstzrange;
BEGIN
    IF NEW.kind <> 'OFF' THEN
        RETURN NEW;
    END IF;
    SELECT timezone INTO tz FROM tenants WHERE id = NEW.tenant_id;
    IF tz IS NULL THEN
        RAISE EXCEPTION 'Estabelecimento não encontrado';
    END IF;
    rng := tstzrange(
        (NEW.day + make_interval(mins => COALESCE(NEW.start_min, 0))) AT TIME ZONE tz,
        (NEW.day + make_interval(mins => COALESCE(NEW.end_min, 1440))) AT TIME ZONE tz,
        '[)');
    IF EXISTS (
        SELECT 1 FROM appointments a
        WHERE a.professional_id = NEW.professional_id
          AND a.status IN ('HOLD', 'CONFIRMED')
          AND a.period && rng
    ) THEN
        RAISE EXCEPTION 'Profissional possui agendamentos neste período';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER schedule_exceptions_no_off_with_appointments
    BEFORE INSERT OR UPDATE ON schedule_exceptions
    FOR EACH ROW EXECUTE FUNCTION block_off_with_appointments();

-- ------------------------------------------------- verificação e comunicação
CREATE TABLE verification_codes (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id   uuid NOT NULL REFERENCES tenants(id),
    phone       text NOT NULL,
    code_hash   text NOT NULL,
    attempts    integer NOT NULL DEFAULT 0,
    expires_at  timestamptz NOT NULL,
    consumed_at timestamptz,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX verification_codes_lookup_idx ON verification_codes (tenant_id, phone, created_at DESC);

CREATE TABLE reminder_rules (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id      uuid NOT NULL REFERENCES tenants(id),
    minutes_before integer NOT NULL CHECK (minutes_before > 0),
    UNIQUE (tenant_id, minutes_before)
);

-- Fila de envio (outbox). Os tipos (REMINDER, BOOKING_CANCELLED, CUSTOMER_BLOCKED...) são definidos no código.
CREATE TABLE notifications (
    id                    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id             uuid NOT NULL REFERENCES tenants(id),
    type                  text NOT NULL,
    channel               text NOT NULL CHECK (channel IN ('WHATSAPP', 'EMAIL', 'PANEL')),
    status                text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'CANCELLED')),
    appointment_id        uuid REFERENCES appointments(id) ON DELETE CASCADE,
    recipient_customer_id uuid REFERENCES customers(id),
    recipient_user_id     uuid REFERENCES users(id),
    payload               jsonb NOT NULL DEFAULT '{}',
    scheduled_for         timestamptz NOT NULL DEFAULT now(),
    sent_at               timestamptz,
    attempts              integer NOT NULL DEFAULT 0,
    created_at            timestamptz NOT NULL DEFAULT now(),
    CHECK (num_nonnulls(recipient_customer_id, recipient_user_id) = 1)
);
CREATE INDEX notifications_pending_idx ON notifications (scheduled_for) WHERE status = 'PENDING';

-- ------------------------------------------------------ Row Level Security
-- A API conecta como agenda_app (sem BYPASSRLS, não é dona das tabelas) e executa, a cada transação:
--   SELECT set_config('app.tenant_id', '<uuid>', true);
-- A dona das tabelas (usuário do Flyway) não sofre RLS; por isso as migrations e as funções abaixo funcionam.
DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY[
        'users', 'professionals', 'services', 'combo_items', 'professional_services',
        'work_windows', 'schedule_exceptions', 'customers', 'customer_blocks',
        'appointments', 'verification_codes', 'reminder_rules', 'notifications'
    ] LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format(
            'CREATE POLICY tenant_isolation ON %I USING (tenant_id = NULLIF(current_setting(''app.tenant_id'', true), '''')::uuid)',
            t);
    END LOOP;
END $$;

-- Cadastro: a API gera o uuid, define app.tenant_id com ele e só então insere o tenant.
ALTER TABLE tenants ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON tenants
    USING (id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

-- Consultas que acontecem antes de existir um tenant na sessão (link público, webhook, login).
CREATE FUNCTION resolve_tenant_by_slug(p_slug text) RETURNS uuid
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public
AS $$ SELECT id FROM tenants WHERE slug = p_slug $$;

CREATE FUNCTION resolve_tenant_by_whatsapp(p_phone_id text) RETURNS uuid
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public
AS $$ SELECT id FROM tenants WHERE whatsapp_phone_id = p_phone_id $$;

CREATE FUNCTION find_login(p_email text)
RETURNS TABLE (user_id uuid, tenant_id uuid, role text, password_hash text)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public
AS $$
    SELECT u.id, u.tenant_id, u.role, u.password_hash
    FROM users u
    WHERE lower(u.email) = lower(p_email) AND u.active
$$;

REVOKE ALL ON FUNCTION resolve_tenant_by_slug(text), resolve_tenant_by_whatsapp(text), find_login(text) FROM PUBLIC;

-- Permissões do usuário da aplicação (o papel é criado em docker/postgres; nos testes ele não existe).
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'agenda_app') THEN
        GRANT USAGE ON SCHEMA public TO agenda_app;
        GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO agenda_app;
        REVOKE ALL ON flyway_schema_history FROM agenda_app;
        GRANT EXECUTE ON FUNCTION resolve_tenant_by_slug(text), resolve_tenant_by_whatsapp(text), find_login(text)
            TO agenda_app;
        ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO agenda_app;
    END IF;
END $$;
