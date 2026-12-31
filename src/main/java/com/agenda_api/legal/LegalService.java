package com.agenda_api.legal;

import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Documentos legais vigentes (versão, data, texto ou URL) e o aceite do dono.
 * Os textos em resources/legal são rascunhos-base: precisam de revisão jurídica antes de valer.
 * Mudar a versão dos termos ou da política na configuração exige novo aceite de todos os donos.
 */
@Service
public class LegalService {

    /** Com url configurada, o texto fica na página apontada e text vem nulo. */
    public record Document(String version, String effectiveDate, String url, String text) {}

    public record ConsentText(String version, String text) {}

    public record Current(Document terms, Document privacy, ConsentText transactionalConsent,
                          ConsentText marketingConsent) {}

    /** required: falta aceitar a versão vigente. enforced: a API bloqueia o dono enquanto required for true. */
    public record AcceptanceStatus(boolean required, boolean enforced, String termsVersion, String privacyVersion,
                                   Instant acceptedAt) {}

    public record AcceptRequest(@Size(max = 40) String termsVersion, @Size(max = 40) String privacyVersion) {}

    private final TermsAcceptanceRepository acceptances;
    private final AuditService audit;
    private final Clock clock;
    private final boolean enforce;
    private final Current current;

    public LegalService(TermsAcceptanceRepository acceptances, AuditService audit, Clock clock,
                        @Value("${agenda.legal.enforce:true}") boolean enforce,
                        @Value("${agenda.legal.terms.version:rascunho-1}") String termsVersion,
                        @Value("${agenda.legal.terms.effective-date:2026-12-30}") String termsDate,
                        @Value("${agenda.legal.terms.url:}") String termsUrl,
                        @Value("${agenda.legal.privacy.version:rascunho-1}") String privacyVersion,
                        @Value("${agenda.legal.privacy.effective-date:2026-12-30}") String privacyDate,
                        @Value("${agenda.legal.privacy.url:}") String privacyUrl,
                        @Value("${agenda.legal.consent.transactional-version:rascunho-1}") String transactionalVersion,
                        @Value("${agenda.legal.consent.marketing-version:rascunho-1}") String marketingVersion) {
        this.acceptances = acceptances;
        this.audit = audit;
        this.clock = clock;
        this.enforce = enforce;
        this.current = new Current(
                document(termsVersion, termsDate, termsUrl, "legal/termos-de-uso.md"),
                document(privacyVersion, privacyDate, privacyUrl, "legal/politica-de-privacidade.md"),
                new ConsentText(transactionalVersion, read("legal/consentimento-transacional.txt")),
                new ConsentText(marketingVersion, read("legal/consentimento-marketing.txt")));
    }

    public Current current() {
        return current;
    }

    public boolean enforced() {
        return enforce;
    }

    public String consentVersion(ConsentType type) {
        return (type == ConsentType.MARKETING ? current.marketingConsent() : current.transactionalConsent()).version();
    }

    /** Checado a cada requisição do dono: bloqueia as áreas administrativas até o aceite da versão vigente. */
    public boolean ownerMustAccept(UUID userId) {
        return enforce && accepted(userId) == null;
    }

    @Transactional(readOnly = true)
    public AcceptanceStatus status() {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER);
        return status(accepted(me.subjectId()));
    }

    /** Idempotente. Só vale para a versão vigente: aceite de versão antiga devolve 409. */
    @Transactional
    public AcceptanceStatus accept(AcceptRequest r) {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER);
        return status(accept(me.subjectId(), r == null ? null : r.termsVersion(), r == null ? null : r.privacyVersion()));
    }

    /** Cadastro: registra o aceite se as versões vieram. Sem elas, o dono aceita depois pelo POST de aceite. */
    public void acceptAtSignup(UUID ownerId, String termsVersion, String privacyVersion) {
        if (termsVersion == null && privacyVersion == null) return;
        accept(ownerId, termsVersion, privacyVersion);
    }

    private TermsAcceptance accept(UUID ownerId, String termsVersion, String privacyVersion) {
        if (termsVersion == null || privacyVersion == null) {
            throw ApiException.badRequest("Informe termsVersion e privacyVersion aceitas");
        }
        if (!current.terms().version().equals(termsVersion) || !current.privacy().version().equals(privacyVersion)) {
            throw ApiException.conflict("Os termos foram atualizados. Leia e aceite a versão atual");
        }
        TermsAcceptance existing = accepted(ownerId);
        if (existing != null) return existing;
        TermsAcceptance saved = acceptances.saveAndFlush(new TermsAcceptance(TenantContext.require(), ownerId,
                termsVersion, privacyVersion, clock.instant()));
        audit.record(AuditEvent.Action.TERMS_ACCEPTED, ownerId, Role.OWNER, null,
                "termos=" + termsVersion + " privacidade=" + privacyVersion);
        return saved;
    }

    private TermsAcceptance accepted(UUID userId) {
        return acceptances.findByUserIdAndTermsVersionAndPrivacyVersion(userId, current.terms().version(),
                current.privacy().version()).orElse(null);
    }

    private AcceptanceStatus status(TermsAcceptance accepted) {
        return new AcceptanceStatus(accepted == null, enforce, current.terms().version(), current.privacy().version(),
                accepted == null ? null : accepted.getAcceptedAt());
    }

    private static Document document(String version, String date, String url, String resource) {
        boolean external = url != null && !url.isBlank();
        return new Document(version, date, external ? url.trim() : null, external ? null : read(resource));
    }

    private static String read(String resource) {
        try {
            return new ClassPathResource(resource).getContentAsString(StandardCharsets.UTF_8).strip();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
