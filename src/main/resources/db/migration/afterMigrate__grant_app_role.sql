-- Roda depois de toda migração e é idempotente: dá ao usuário da aplicação só o que ele precisa.
GRANT USAGE ON SCHEMA public TO agenda_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO agenda_app;
REVOKE ALL ON flyway_schema_history FROM agenda_app;
GRANT EXECUTE ON FUNCTION resolve_tenant_by_slug(text), resolve_tenant_by_whatsapp(text), find_login(text), list_tenant_ids()
    TO agenda_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO agenda_app;
