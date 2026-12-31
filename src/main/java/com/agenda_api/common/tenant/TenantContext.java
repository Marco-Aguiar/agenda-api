package com.agenda_api.common.tenant;

import org.slf4j.MDC;

import java.util.Optional;
import java.util.UUID;

/** Guarda o estabelecimento (tenant) da requisição atual, na thread que a processa. */
public final class TenantContext {

    private static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();

    private TenantContext() {}

    public static void set(UUID tenantId) {
        CURRENT.set(tenantId);
        MDC.put("tenantId", String.valueOf(tenantId));
    }

    public static Optional<UUID> get() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static UUID require() {
        return get().orElseThrow(() -> new IllegalStateException("Nenhum estabelecimento na requisição"));
    }

    public static void clear() {
        CURRENT.remove();
        MDC.remove("tenantId");
    }
}
