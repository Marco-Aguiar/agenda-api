ALTER TABLE notifications
    ADD COLUMN template_name text,
    ADD COLUMN template_language text,
    ADD COLUMN template_parameters jsonb,
    ADD COLUMN template_authentication boolean NOT NULL DEFAULT false;
