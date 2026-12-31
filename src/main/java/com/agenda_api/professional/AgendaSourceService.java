package com.agenda_api.professional;

import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.integration.GoogleCalendarService;
import com.agenda_api.integration.IntegrationToken;
import com.agenda_api.integration.IntegrationTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Fonte da verdade da agenda de cada profissional. Só é elegível para o link público, o rodízio e o bot
 * quem tem Google Agenda conectado ou declarou que usa somente a agenda interna. O Google prevalece.
 */
@Service
public class AgendaSourceService {

    public enum Source { GOOGLE, INTERNAL, NONE }

    /** internalDeclaredAt/By: quem fez a declaração de agenda interna vigente e quando; nulos se não há. */
    public record AgendaSourceView(UUID professionalId, Source source, boolean eligible, boolean googleConnected,
                                   Instant internalDeclaredAt, UUID internalDeclaredBy) {}

    private final AgendaDeclarationRepository declarations;
    private final IntegrationTokenRepository tokens;
    private final Clock clock;

    public AgendaSourceService(AgendaDeclarationRepository declarations, IntegrationTokenRepository tokens, Clock clock) {
        this.declarations = declarations;
        this.tokens = tokens;
        this.clock = clock;
    }

    /** Profissionais do estabelecimento atual com fonte da agenda definida. */
    @Transactional(readOnly = true)
    public Set<UUID> eligibleIds() {
        Set<UUID> ids = new HashSet<>();
        tokens.findByProvider(GoogleCalendarService.PROVIDER).forEach(t -> ids.add(t.getProfessionalId()));
        declarations.findByRevokedAtIsNull().forEach(d -> ids.add(d.getProfessionalId()));
        return ids;
    }

    @Transactional(readOnly = true)
    public AgendaSourceView view(UUID professionalId) {
        boolean google = google(professionalId).isPresent();
        Optional<AgendaDeclaration> internal = declarations.findByProfessionalIdAndRevokedAtIsNull(professionalId);
        Source source = google ? Source.GOOGLE : internal.isPresent() ? Source.INTERNAL : Source.NONE;
        return new AgendaSourceView(professionalId, source, source != Source.NONE, google,
                internal.map(AgendaDeclaration::getDeclaredAt).orElse(null),
                internal.map(AgendaDeclaration::getDeclaredBy).orElse(null));
    }

    /** Idempotente: declaração já vigente continua com quem declarou primeiro. */
    @Transactional
    public void declareInternal(UUID professionalId, UUID userId) {
        if (google(professionalId).isPresent()) {
            throw ApiException.conflict("O Google Agenda está conectado e é a fonte da agenda. Desconecte-o para usar somente a agenda interna");
        }
        if (declarations.findByProfessionalIdAndRevokedAtIsNull(professionalId).isEmpty()) {
            declarations.saveAndFlush(new AgendaDeclaration(TenantContext.require(), professionalId, userId, clock.instant()));
        }
    }

    @Transactional
    public void revokeInternal(UUID professionalId, UUID userId) {
        revoke(professionalId, userId, "REVOKED");
    }

    /** O Google passa a ser a fonte: a declaração de agenda interna deixa de valer. */
    @Transactional
    public void onGoogleConnected(UUID professionalId, UUID userId) {
        revoke(professionalId, userId, "GOOGLE_CONNECTED");
    }

    private void revoke(UUID professionalId, UUID userId, String reason) {
        declarations.findByProfessionalIdAndRevokedAtIsNull(professionalId)
                .ifPresent(d -> d.revoke(userId, clock.instant(), reason));
    }

    private Optional<IntegrationToken> google(UUID professionalId) {
        return tokens.findByProfessionalIdAndProvider(professionalId, GoogleCalendarService.PROVIDER);
    }
}
