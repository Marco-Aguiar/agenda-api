package com.agenda_api.common.tenant;

import org.springframework.stereotype.Component;

import java.util.UUID;

/** Executa um trecho "como" um estabelecimento: usado pelos jobs em segundo plano. */
@Component
public class TenantRunner {

    public void runAs(UUID tenantId, Runnable job) {
        UUID previous = TenantContext.get().orElse(null);
        TenantContext.set(tenantId);
        try {
            job.run();
        } finally {
            if (previous == null) TenantContext.clear();
            else TenantContext.set(previous);
        }
    }
}
