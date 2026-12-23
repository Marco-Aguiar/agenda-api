-- V7: adiciona papel MANAGER ao sistema.
-- MANAGER tem acesso operacional completo (agenda, equipe, catálogo, clientes)
-- mas não pode alterar configurações do estabelecimento nem criar/desativar profissionais.

ALTER TABLE users DROP CONSTRAINT users_role_check;
ALTER TABLE users ADD CONSTRAINT users_role_check
    CHECK (role IN ('OWNER', 'MANAGER', 'PROFESSIONAL'));
