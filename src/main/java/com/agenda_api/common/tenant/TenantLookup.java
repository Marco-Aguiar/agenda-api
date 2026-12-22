package com.agenda_api.common.tenant;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Consultas que acontecem antes de existir um estabelecimento na requisição (link público, webhook,
 * login, jobs). Usam as funções SECURITY DEFINER criadas nas migrations, que contornam o RLS de
 * forma controlada: só devolvem o mínimo necessário.
 */
@Component
public class TenantLookup {

    public record LoginRow(UUID userId, UUID tenantId, String role, String passwordHash, String name) {}

    public record ResetTokenRow(UUID userId, UUID tenantId, Instant expiresAt, Instant usedAt) {}

    private final JdbcTemplate jdbc;

    public TenantLookup(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    public Optional<UUID> bySlug(String slug) {
        return first(jdbc.queryForList("SELECT resolve_tenant_by_slug(?)", UUID.class, slug));
    }

    public Optional<UUID> byWhatsappPhoneId(String phoneNumberId) {
        return first(jdbc.queryForList("SELECT resolve_tenant_by_whatsapp(?)", UUID.class, phoneNumberId));
    }

    public List<UUID> allTenantIds() {
        return jdbc.queryForList("SELECT list_tenant_ids()", UUID.class);
    }

    public Optional<LoginRow> findLogin(String email) {
        List<LoginRow> rows = jdbc.query(
                "SELECT user_id, tenant_id, role, password_hash, name FROM find_login(?)",
                (rs, n) -> new LoginRow(rs.getObject("user_id", UUID.class), rs.getObject("tenant_id", UUID.class),
                        rs.getString("role"), rs.getString("password_hash"), rs.getString("name")),
                email);
        return rows.stream().findFirst();
    }

    public Optional<ResetTokenRow> findResetToken(String tokenHash) {
        List<ResetTokenRow> rows = jdbc.query(
                "SELECT user_id, tenant_id, expires_at, used_at FROM find_reset_token(?)",
                (rs, n) -> new ResetTokenRow(
                        rs.getObject("user_id", UUID.class),
                        rs.getObject("tenant_id", UUID.class),
                        rs.getObject("expires_at", Instant.class),
                        rs.getObject("used_at", Instant.class)),
                tokenHash);
        return rows.stream().findFirst();
    }

    private static Optional<UUID> first(List<UUID> ids) {
        return ids.isEmpty() ? Optional.empty() : Optional.ofNullable(ids.get(0));
    }
}
