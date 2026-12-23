package com.agenda_api.integration;

import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class GoogleCalendarService {

    private static final String PROVIDER = "google_calendar";
    private static final List<String> SCOPES = List.of(CalendarScopes.CALENDAR_EVENTS);

    private final IntegrationTokenRepository tokens;
    private final ProfessionalRepository professionals;
    private final GoogleAuthorizationCodeFlow flow;
    private final String redirectUri;
    private final String clientId;
    private final String clientSecret;

    public GoogleCalendarService(IntegrationTokenRepository tokens,
                                 ProfessionalRepository professionals,
                                 @Value("${agenda.google.client-id}") String clientId,
                                 @Value("${agenda.google.client-secret}") String clientSecret,
                                 @Value("${agenda.google.redirect-uri}") String redirectUri) {
        this.tokens = tokens;
        this.professionals = professionals;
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

    public String buildAuthUrl(UUID tenantId, UUID professionalId) {
        AuthorizationCodeRequestUrl url = flow.newAuthorizationUrl()
                .setRedirectUri(redirectUri)
                .setState(tenantId + ":" + professionalId);
        return url.build();
    }

    @Transactional
    public void handleCallback(String code, String state) {
        String[] parts = state.split(":");
        UUID tenantId = UUID.fromString(parts[0]);
        UUID professionalId = UUID.fromString(parts[1]);
        TenantContext.set(tenantId);
        Professional professional = professionals.findById(professionalId)
                .orElseThrow(() -> ApiException.notFound("Profissional não encontrado"));

        TokenResponse response;
        try {
            response = flow.newTokenRequest(code).setRedirectUri(redirectUri).execute();
        } catch (IOException e) {
            throw ApiException.badRequest("Falha ao trocar código por token: " + e.getMessage());
        }

        Instant expiresAt = response.getExpiresInSeconds() != null
                ? Instant.now().plusSeconds(response.getExpiresInSeconds())
                : null;

        // tenantId already resolved from state above
        tokens.findByProfessionalIdAndProvider(professionalId, PROVIDER)
                .ifPresentOrElse(
                        t -> t.refresh(response.getAccessToken(), response.getRefreshToken(), expiresAt),
                        () -> tokens.save(new IntegrationToken(
                                tenantId, professionalId, PROVIDER,
                                response.getAccessToken(), response.getRefreshToken(),
                                expiresAt, String.join(" ", SCOPES)))
                );
    }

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
