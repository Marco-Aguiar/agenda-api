package com.agenda_api.auth;

import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {}

    /** slug e phone são opcionais. Sem slug, ele é gerado a partir do nome do estabelecimento. */
    public record SignupRequest(String businessName, String slug, String ownerName, String email, String phone,
                                String password) {}

    public record LoginRequest(String email, String password) {}

    public record AuthResponse(String token, UUID userId, UUID tenantId, Role role, String name) {}

    public record MeResponse(UUID userId, UUID tenantId, Role role, String name, String email, UUID professionalId) {}

    public record ForgotPasswordRequest(String email) {}

    public record ResetPasswordRequest(String token, String newPassword) {}
}
