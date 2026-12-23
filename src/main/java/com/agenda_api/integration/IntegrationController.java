package com.agenda_api.integration;

import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.professional.Professional;
import com.agenda_api.professional.ProfessionalRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/integrations/google")
public class IntegrationController {

    private final GoogleCalendarService googleCalendarService;
    private final ProfessionalRepository professionals;

    public IntegrationController(GoogleCalendarService googleCalendarService,
                                 ProfessionalRepository professionals) {
        this.googleCalendarService = googleCalendarService;
        this.professionals = professionals;
    }

    /** Inicia o fluxo OAuth. Profissional autenticado clica em "Conectar Google Agenda". */
    @GetMapping("/connect")
    public void connect(jakarta.servlet.http.HttpServletResponse response) throws java.io.IOException {
        AuthPrincipal p = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        Professional professional = professionals.findByUserId(p.subjectId())
                .orElseThrow(() -> ApiException.notFound("Profissional não encontrado"));
        String url = googleCalendarService.buildAuthUrl(professional.getTenantId(), professional.getId());
        response.sendRedirect(url);
    }

    /** Callback do Google após o profissional autorizar. */
    @GetMapping("/callback")
    public org.springframework.http.ResponseEntity<Void> callback(
            @RequestParam String code,
            @RequestParam String state) {
        // Parse state here so TenantContext is set before @Transactional opens the connection
        String[] parts = state.split(":");
        com.agenda_api.common.tenant.TenantContext.set(java.util.UUID.fromString(parts[0]));
        try {
            googleCalendarService.handleCallback(code, state);
        } finally {
            com.agenda_api.common.tenant.TenantContext.clear();
        }
        return org.springframework.http.ResponseEntity.status(org.springframework.http.HttpStatus.FOUND)
                .location(java.net.URI.create("/?google_connected=true"))
                .build();
    }

    /** Desconecta o Google Agenda do profissional autenticado. */
    @DeleteMapping("/disconnect")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void disconnect() {
        AuthPrincipal p = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        Professional professional = professionals.findByUserId(p.subjectId())
                .orElseThrow(() -> ApiException.notFound("Profissional não encontrado"));
        googleCalendarService.disconnect(professional.getId());
    }

    /** Retorna se o profissional autenticado tem Google Agenda conectado. */
    @GetMapping("/status")
    public ConnectedStatus status() {
        AuthPrincipal p = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        Professional professional = professionals.findByUserId(p.subjectId())
                .orElseThrow(() -> ApiException.notFound("Profissional não encontrado"));
        return new ConnectedStatus(googleCalendarService.isConnected(professional.getId()));
    }

    public record ConnectedStatus(boolean connected) {}
}
