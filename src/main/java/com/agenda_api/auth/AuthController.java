package com.agenda_api.auth;

import jakarta.validation.Valid;
import com.agenda_api.auth.AuthDtos.AuthResponse;
import com.agenda_api.auth.AuthDtos.CreateManagerRequest;
import com.agenda_api.auth.AuthDtos.ForgotPasswordRequest;
import com.agenda_api.auth.AuthDtos.LoginRequest;
import com.agenda_api.auth.AuthDtos.ManagerView;
import com.agenda_api.auth.AuthDtos.MeResponse;
import com.agenda_api.auth.AuthDtos.ResetPasswordRequest;
import com.agenda_api.auth.AuthDtos.SignupRequest;
import com.agenda_api.auth.AuthDtos.SwitchTenantRequest;
import com.agenda_api.auth.AuthDtos.TokenResponse;
import com.agenda_api.auth.AuthDtos.UpdateManagerActiveRequest;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService service;
    private final SessionCookies cookies;
    private final RevokedSessions revoked;

    public AuthController(AuthService service, SessionCookies cookies, RevokedSessions revoked) {
        this.service = service;
        this.cookies = cookies;
        this.revoked = revoked;
    }

    /** Cadastro self-service: cria o estabelecimento e o usuário dono, e já abre a sessão (cookie; o token no corpo é legado). */
    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse signup(@Valid @RequestBody SignupRequest request, HttpServletResponse response) {
        UUID tenantId = UUID.randomUUID();
        TenantContext.set(tenantId); // precisa estar definido antes da transação abrir
        try {
            AuthResponse auth = service.signup(tenantId, request);
            cookies.setStaff(response, auth.token());
            return auth;
        } catch (DataIntegrityViolationException e) {
            String detail = String.valueOf(e.getMostSpecificCause().getMessage());
            if (detail.contains("users_email_key")) throw ApiException.conflict("Este e-mail já está cadastrado");
            if (detail.contains("tenants_slug_key")) {
                throw ApiException.conflict("Este endereço já está em uso. Informe outro em 'slug'");
            }
            throw e;
        }
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request, HttpServletResponse response) {
        AuthResponse auth = service.login(request);
        cookies.setStaff(response, auth.token());
        return auth;
    }

    /** Aberto e idempotente: apaga o cookie e revoga o token que veio (cookie ou Bearer), se veio algum. */
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        String token = SessionCookies.token(request);
        if (token != null) revoked.revoke(token, AuthService.STAFF_TOKEN_TTL);
        cookies.clearStaff(response);
    }

    @GetMapping("/me")
    public MeResponse me() {
        return service.me();
    }

    @PostMapping("/switch-tenant")
    public TokenResponse switchTenant(@Valid @RequestBody SwitchTenantRequest request, HttpServletResponse response) {
        TokenResponse token = service.switchTenant(request);
        cookies.setStaff(response, token.token()); // substitui o cookie: só existe uma sessão de equipe por navegador
        return token;
    }

    @PostMapping("/managers")
    @ResponseStatus(HttpStatus.CREATED)
    public ManagerView createManager(@Valid @RequestBody CreateManagerRequest request) {
        return service.createManager(request);
    }

    @GetMapping("/managers")
    public List<ManagerView> managers() {
        return service.managers();
    }

    @PatchMapping("/managers/{id}/active")
    public ManagerView updateManagerActive(@PathVariable UUID id,
                                           @Valid @RequestBody UpdateManagerActiveRequest request) {
        return service.updateManagerActive(id, request != null ? request.active() : null);
    }

    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        service.forgotPassword(request != null ? request.email() : null);
    }

    @PostMapping("/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        service.resetPassword(request.token(), request.newPassword());
    }
}
