-- Roda antes de toda migração. Garante o usuário da aplicação (sujeito ao RLS, não é dono das tabelas).
-- A senha vem de spring.flyway.placeholders.apppassword, que lê a variável DB_APP_PASSWORD.
-- Atenção: a senha não pode conter aspas simples.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'agenda_app') THEN
        CREATE ROLE agenda_app LOGIN PASSWORD '${apppassword}' NOSUPERUSER NOBYPASSRLS;
    ELSE
        ALTER ROLE agenda_app WITH LOGIN PASSWORD '${apppassword}' NOSUPERUSER NOBYPASSRLS;
    END IF;
END $$;
