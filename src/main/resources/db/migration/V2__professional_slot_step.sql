-- V2: grade de horários por profissional (minutos entre um início de atendimento e o próximo).
ALTER TABLE professionals
    ADD COLUMN slot_step_min integer NOT NULL DEFAULT 30 CHECK (slot_step_min BETWEEN 5 AND 240);
