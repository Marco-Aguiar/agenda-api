package com.agenda_api.auth;

import java.util.List;
import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {}

    /** slug e phone são opcionais. Sem slug, ele é gerado a partir do nome do estabelecimento. */
    public record SignupRequest(String businessName, String slug, String ownerName, String email, String phone,
                                String password) {}

    public record LoginRequest(String email, String password) {}

    public record AuthResponse(String token, UUID userId, UUID tenantId, Role role, String name) {}

    public record TenantRef(UUID id, String slug, String name, String logoUrl, Role role) {}

    public record MeResponse(UUID userId, UUID tenantId, Role role, String name, String email, UUID professionalId,
                             List<TenantRef> tenants) {}

    public record CreateManagerRequest(String name, String email, String phone, String password) {}

    public record ManagerView(UUID userId, UUID tenantId, Role role, String name, String email, boolean active) {}

    public record UpdateManagerActiveRequest(Boolean active) {}

    public record SwitchTenantRequest(UUID tenantId) {}

    public record TokenResponse(String token) {}

    public record ForgotPasswordRequest(String email) {}

    public record ResetPasswordRequest(String token, String newPassword) {}
}
