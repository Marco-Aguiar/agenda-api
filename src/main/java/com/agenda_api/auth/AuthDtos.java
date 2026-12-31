package com.agenda_api.auth;

import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {}

    /**
     * slug e phone são opcionais. Sem slug, ele é gerado a partir do nome do estabelecimento.
     * acceptedTermsVersion e acceptedPrivacyVersion: versões que o dono leu e aceitou na tela de cadastro
     * (GET /api/legal). Sem elas o cadastro funciona, mas o painel fica bloqueado até o aceite.
     */
    public record SignupRequest(@Size(max = 120) String businessName, @Size(max = 120) String slug, @Size(max = 120) String ownerName, @Size(max = 254) String email, @Size(max = 32) String phone,
                                @Size(max = 256) String password,
                                @Size(max = 40) String acceptedTermsVersion, @Size(max = 40) String acceptedPrivacyVersion) {}

    public record LoginRequest(@Size(max = 254) String email, @Size(max = 256) String password) {}

    public record AuthResponse(String token, UUID userId, UUID tenantId, Role role, String name) {}

    public record TenantRef(UUID id, String slug, String name, String logoUrl, Role role) {}

    public record MeResponse(UUID userId, UUID tenantId, Role role, String name, String email, UUID professionalId,
                             List<TenantRef> tenants) {}

    public record CreateManagerRequest(@Size(max = 120) String name, @Size(max = 254) String email, @Size(max = 32) String phone, @Size(max = 256) String password) {}

    public record ManagerView(UUID userId, UUID tenantId, Role role, String name, String email, boolean active) {}

    public record UpdateManagerActiveRequest(Boolean active) {}

    public record SwitchTenantRequest(UUID tenantId) {}

    public record TokenResponse(String token) {}

    public record ForgotPasswordRequest(@Size(max = 254) String email) {}

    public record ResetPasswordRequest(@Size(max = 512) String token, @Size(max = 256) String newPassword) {}
}
