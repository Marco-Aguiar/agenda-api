package com.agenda_api.booking;

import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.common.tenant.TenantLookup;
import com.agenda_api.customer.CustomerRepository;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Nas rotas públicas o estabelecimento vem do slug da URL. Se houver token, ele precisa ser do mesmo estabelecimento. */
@Component
public class PublicTenantBinder {

    private final TenantLookup lookup;
    private final CustomerRepository customers;

    public PublicTenantBinder(TenantLookup lookup, CustomerRepository customers) {
        this.lookup = lookup;
        this.customers = customers;
    }

    public UUID bind(String slug) {
        UUID tenantId = lookup.bySlug(slug).orElseThrow(() -> ApiException.notFound("Estabelecimento não encontrado"));
        CurrentUser.get().ifPresent(p -> {
            if (!p.tenantId().equals(tenantId)) throw ApiException.forbidden("Token de outro estabelecimento");
        });
        TenantContext.set(tenantId);
        return tenantId;
    }

    /**
     * Rotas da área do cliente: exige o token emitido depois da verificação do celular.
     * Token de cliente excluído (anonimizado) deixa de valer na hora, sem esperar expirar.
     */
    public UUID requireCustomer(String slug) {
        bind(slug);
        AuthPrincipal principal = CurrentUser.requireRole(Role.CUSTOMER);
        customers.findById(principal.subjectId()).filter(c -> c.getAnonymizedAt() == null)
                .orElseThrow(() -> ApiException.unauthorized("Não autenticado"));
        return principal.subjectId();
    }
}
