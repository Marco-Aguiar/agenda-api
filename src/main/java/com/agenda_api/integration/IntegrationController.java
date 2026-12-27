package com.agenda_api.integration;

import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.professional.Professional;
import com.agenda_api.professional.ProfessionalRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/integrations/google")
public class IntegrationController {

    private final GoogleCalendarService googleCalendarService;
    private final ProfessionalRepository professionals;
    private final String frontendUrl;

    public IntegrationController(GoogleCalendarService googleCalendarService,
                                 ProfessionalRepository professionals,
                                 @Value("${agenda.frontend-url:http://localhost:5173}") String frontendUrl) {
        this.googleCalendarService = googleCalendarService;
        this.professionals = professionals;
        this.frontendUrl = frontendUrl;
    }

    /** Inicia o fluxo OAuth. Retorna a URL do Google para o frontend redirecionar. */
    @GetMapping("/connect")
    public ConnectUrl connect() {
        AuthPrincipal principal = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        Professional professional = currentProfessional(principal);
        String url = googleCalendarService.buildAuthUrl(
                principal.subjectId(), professional.getTenantId(), professional.getId());
        return new ConnectUrl(url);
    }

    public record ConnectUrl(String url) {
    }

    /** Callback do Google após o profissional autorizar. */
    @GetMapping("/callback")
    public ResponseEntity<Void> callback(@RequestParam String code,
                                         @RequestParam String state) {
        GoogleOAuthStateStore.PendingConnection pending =
                googleCalendarService.resolveCallback(state);

        TenantContext.set(pending.tenantId());
        try {
            googleCalendarService.completeCallback(code, pending);
        } finally {
            TenantContext.clear();
        }

        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(frontendBaseUrl() + "/?google_connected=true"))
                .build();
    }

    /** Desconecta o Google Agenda do profissional autenticado. */
    @DeleteMapping("/disconnect")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void disconnect() {
        AuthPrincipal principal = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        Professional professional = currentProfessional(principal);
        googleCalendarService.disconnect(professional.getId());
    }

    /** Retorna se o profissional autenticado tem Google Agenda conectado. */
    @GetMapping("/status")
    public ConnectedStatus status() {
        AuthPrincipal principal = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        Professional professional = currentProfessional(principal);
        return new ConnectedStatus(googleCalendarService.isConnected(professional.getId()));
    }

    public record ConnectedStatus(boolean connected) {
    }

    private Professional currentProfessional(AuthPrincipal principal) {
        Professional professional = professionals.findByUserId(principal.subjectId())
                .orElseThrow(() -> ApiException.notFound("Profissional não encontrado"));

        if (!principal.tenantId().equals(professional.getTenantId())) {
            throw ApiException.forbidden("Profissional não pertence a este estabelecimento");
        }
        return professional;
    }

    private String frontendBaseUrl() {
        return frontendUrl.endsWith("/")
                ? frontendUrl.substring(0, frontendUrl.length() - 1)
                : frontendUrl;
    }
}
