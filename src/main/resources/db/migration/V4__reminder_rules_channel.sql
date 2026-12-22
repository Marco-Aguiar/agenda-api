-- V4: adiciona canal de envio às regras de lembrete (WHATSAPP ou EMAIL).
ALTER TABLE reminder_rules
    ADD COLUMN channel text NOT NULL DEFAULT 'WHATSAPP' CHECK (channel IN ('WHATSAPP', 'EMAIL'));
