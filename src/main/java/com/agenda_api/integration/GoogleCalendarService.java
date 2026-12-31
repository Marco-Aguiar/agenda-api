package com.agenda_api.integration;

import com.agenda_api.common.error.ApiException;
import com.agenda_api.professional.AgendaSourceService;
import com.agenda_api.professional.Professional;
import com.agenda_api.professional.ProfessionalRepository;
import com.google.api.client.auth.oauth2.AuthorizationCodeRequestUrl;
import com.google.api.client.auth.oauth2.TokenResponse;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.googleapis.auth.oauth2.GoogleClientSecrets;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.calendar.CalendarScopes;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class GoogleCalendarService {

    public static final String PROVIDER = "google_calendar";
    private static final List<String> SCOPES = List.of(CalendarScopes.CALENDAR_EVENTS);

    private final IntegrationTokenRepository tokens;
    private final ProfessionalRepository professionals;
    private final GoogleOAuthStateStore stateStore;
    private final AgendaSourceService agendaSources;
    private final GoogleAuthorizationCodeFlow flow;
    private final String redirectUri;
    private final String clientId;
    private final String clientSecret;

    public GoogleCalendarService(IntegrationTokenRepository tokens,
                                 ProfessionalRepository professionals,
                                 GoogleOAuthStateStore stateStore,
                                 AgendaSourceService agendaSources,
                                 @Value("${agenda.google.client-id}") String clientId,
                                 @Value("${agenda.google.client-secret}") String clientSecret,
                                 @Value("${agenda.google.redirect-uri}") String redirectUri) {
        this.tokens = tokens;
        this.professionals = professionals;
        this.stateStore = stateStore;
        this.agendaSources = agendaSources;
        this.redirectUri = redirectUri;
        this.clientId = clientId;
        this.clientSecret = clientSecret;

        GoogleClientSecrets.Details details = new GoogleClientSecrets.Details()
                .setClientId(clientId)
                .setClientSecret(clientSecret);
        GoogleClientSecrets secrets = new GoogleClientSecrets().setInstalled(details);

        try {
            this.flow = new GoogleAuthorizationCodeFlow.Builder(
                    new NetHttpTransport(), GsonFactory.getDefaultInstance(), secrets, SCOPES)
                    .setAccessType("offline")
                    .build();
        } catch (Exception e) {
            throw new IllegalStateException("Falha ao inicializar Google OAuth flow", e);
        }
    }

    public String buildAuthUrl(UUID userId, UUID tenantId, UUID professionalId) {
        String state = stateStore.issue(new GoogleOAuthStateStore.PendingConnection(
                tenantId, professionalId, userId));
        AuthorizationCodeRequestUrl url = flow.newAuthorizationUrl()
                .setRedirectUri(redirectUri)
                .setApprovalPrompt("force")
                .setState(state);
        return url.build();
    }

    /**
     * Consome o state antes de abrir a transação do callback.
     *
     * Isso permite ao controller definir o TenantContext a partir de um dado
     * guardado no servidor, nunca de identificadores enviados pelo navegador.
     * State ausente, expirado, forjado ou reutilizado é rejeitado aqui.
     */
    public GoogleOAuthStateStore.PendingConnection resolveCallback(String state) {
        return stateStore.consume(state)
                .orElseThrow(() -> ApiException.badRequest("Estado OAuth inválido ou expirado"));
    }

    /** Conectar muda a fonte da agenda do profissional para o Google: o link público precisa refletir. */
    @CacheEvict(value = "publicInfo", key = "T(com.agenda_api.common.tenant.TenantContext).require().toString()")
    @Transactional
    public void completeCallback(String code, GoogleOAuthStateStore.PendingConnection pending) {
        Professional professional = professionals.findById(pending.professionalId())
                .orElseThrow(() -> ApiException.notFound("Profissional não encontrado"));

        if (!pending.tenantId().equals(professional.getTenantId())
                || !pending.userId().equals(professional.getUserId())) {
            throw ApiException.forbidden("Estado OAuth não pertence a este profissional");
        }

        TokenResponse response;
        try {
            response = flow.newTokenRequest(code).setRedirectUri(redirectUri).execute();
        } catch (IOException e) {
            throw ApiException.badRequest("Falha ao trocar código por token");
        }

        Instant expiresAt = response.getExpiresInSeconds() != null
                ? Instant.now().plusSeconds(response.getExpiresInSeconds())
                : null;

        tokens.findByProfessionalIdAndProvider(pending.professionalId(), PROVIDER)
                .ifPresentOrElse(
                        t -> t.refresh(response.getAccessToken(), response.getRefreshToken(), expiresAt),
                        () -> tokens.save(new IntegrationToken(
                                pending.tenantId(), pending.professionalId(), PROVIDER,
                                response.getAccessToken(), response.getRefreshToken(),
                                expiresAt, String.join(" ", SCOPES)))
                );
        agendaSources.onGoogleConnected(pending.professionalId(), pending.userId());
    }

    /**
     * Persiste o access token renovado pela biblioteca do Google.
     * Sem isso, toda chamada depois da expiração tenta renovar de novo e uma
     * eventual rotação do refresh token se perde.
     */
    @Transactional
    public void updateRefreshedToken(UUID professionalId, String accessToken,
                                     String refreshToken, Instant expiresAt) {
        if (accessToken == null || accessToken.isBlank()) return;
        tokens.findByProfessionalIdAndProvider(professionalId, PROVIDER)
                .ifPresent(token -> token.refresh(accessToken, refreshToken, expiresAt));
    }

    /** Sem Google e sem declaração de agenda interna, o profissional volta a ficar inelegível. */
    @CacheEvict(value = "publicInfo", key = "T(com.agenda_api.common.tenant.TenantContext).require().toString()")
    @Transactional
    public void disconnect(UUID professionalId) {
        tokens.deleteByProfessionalIdAndProvider(professionalId, PROVIDER);
    }

    @Transactional(readOnly = true)
    public boolean isConnected(UUID professionalId) {
        return tokens.findByProfessionalIdAndProvider(professionalId, PROVIDER).isPresent();
    }

    public IntegrationToken requireToken(UUID professionalId) {
        return tokens.findByProfessionalIdAndProvider(professionalId, PROVIDER)
                .orElse(null);
    }

    public GoogleAuthorizationCodeFlow getFlow() { return flow; }
    public String getRedirectUri() { return redirectUri; }
    public String getClientId() { return clientId; }
    public String getClientSecret() { return clientSecret; }
}
