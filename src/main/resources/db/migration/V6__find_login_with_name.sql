-- V6: adds name column to find_login return type so POST /api/auth/login can populate AuthResponse.name
DROP FUNCTION find_login(text);

CREATE FUNCTION find_login(p_email text)
RETURNS TABLE (user_id uuid, tenant_id uuid, role text, password_hash text, name text)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public
AS $$
    SELECT u.id, u.tenant_id, u.role, u.password_hash, u.name
    FROM users u
    WHERE lower(u.email) = lower(p_email) AND u.active
$$;

REVOKE ALL ON FUNCTION find_login(text) FROM PUBLIC;
-- afterMigrate__grant_app_role.sql re-grants EXECUTE to agenda_app automatically.
