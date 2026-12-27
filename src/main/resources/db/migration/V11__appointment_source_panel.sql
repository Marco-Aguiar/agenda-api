-- V11: agendamento manual criado pela equipe no painel.
ALTER TABLE appointments DROP CONSTRAINT IF EXISTS appointments_source_check;
ALTER TABLE appointments ADD CONSTRAINT appointments_source_check
    CHECK (source IN ('LINK', 'WHATSAPP', 'PANEL'));