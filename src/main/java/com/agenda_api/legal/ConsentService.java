package com.agenda_api.legal;

import com.agenda_api.appointment.AppointmentSource;
import com.agenda_api.auth.Role;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.customer.Customer;
import com.agenda_api.customer.CustomerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Consentimentos do cliente final. O transacional (agendar e receber confirmação/lembrete) é separado do
 * de marketing (reativação): mensagem transacional nunca consulta o de marketing.
 * staffId nulo = foi o próprio cliente (link público); preenchido = alguém da equipe registrou pelo painel.
 */
@Service
public class ConsentService {

    public record ConsentView(UUID id, ConsentType type, String textVersion, AppointmentSource source,
                              Instant grantedAt, Instant revokedAt, AppointmentSource revokedSource) {}

    /** transactional/marketing: há consentimento vigente. history: tudo, do mais recente para o mais antigo. */
    public record ConsentStatus(UUID customerId, boolean transactional, boolean marketing, List<ConsentView> history) {}

    private final CustomerConsentRepository consents;
    private final CustomerRepository customers;
    private final LegalService legal;
    private final AuditService audit;
    private final Clock clock;

    public ConsentService(CustomerConsentRepository consents, CustomerRepository customers, LegalService legal,
                          AuditService audit, Clock clock) {
        this.consents = consents;
        this.customers = customers;
        this.legal = legal;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public boolean hasActive(UUID customerId, ConsentType type) {
        return consents.findByCustomerIdAndTypeAndRevokedAtIsNull(customerId, type).isPresent();
    }

    @Transactional(readOnly = true)
    public ConsentStatus status(UUID customerId) {
        List<ConsentView> history = consents.findByCustomerIdOrderByGrantedAtDesc(customerId).stream()
                .map(c -> new ConsentView(c.getId(), c.getType(), c.getTextVersion(), c.getSource(), c.getGrantedAt(),
                        c.getRevokedAt(), c.getRevokedSource()))
                .toList();
        return new ConsentStatus(customerId, active(history, ConsentType.TRANSACTIONAL),
                active(history, ConsentType.MARKETING), history);
    }

    /**
     * Link público: sem o aceite transacional não se agenda (quando agenda.legal.enforce está ligado).
     * Cliente já identificado e com consentimento vigente não precisa aceitar de novo; customerId nulo = ainda
     * não identificado, então o aceite é sempre exigido.
     * Sem @Transactional de propósito: o /confirm roda com noRollbackFor, e uma exceção atravessando um
     * proxy transacional aqui marcaria a transação dele para rollback.
     */
    public void requireTransactional(UUID customerId, Boolean accepted) {
        if (!legal.enforced() || Boolean.TRUE.equals(accepted)) return;
        if (customerId != null && hasActive(customerId, ConsentType.TRANSACTIONAL)) return;
        throw ApiException.badRequest("Para agendar, aceite receber as mensagens sobre o seu agendamento");
    }

    /** Agendamento confirmado pelo link público: grava o que o cliente marcou. false ou nulo não revoga nada. */
    @Transactional
    public void recordFromBooking(UUID customerId, Boolean transactional, Boolean marketing) {
        if (Boolean.TRUE.equals(transactional)) grant(customerId, ConsentType.TRANSACTIONAL, AppointmentSource.LINK, null);
        if (Boolean.TRUE.equals(marketing)) grant(customerId, ConsentType.MARKETING, AppointmentSource.LINK, null);
    }

    /** Idempotente: com consentimento vigente, nada muda. Consentir com marketing desfaz o opt-out de reativação. */
    @Transactional
    public void grant(UUID customerId, ConsentType type, AppointmentSource source, UUID staffId) {
        Customer customer = customers.findById(customerId)
                .filter(c -> c.getAnonymizedAt() == null)
                .orElseThrow(() -> ApiException.notFound("Cliente não encontrado"));
        if (type == ConsentType.MARKETING && customer.getReactivationOptOutAt() != null) {
            customer.setReactivationOptOut(null, null);
            customers.save(customer);
        }
        if (hasActive(customerId, type)) return;
        String version = legal.consentVersion(type);
        consents.saveAndFlush(new CustomerConsent(TenantContext.require(), customerId, type, version, source,
                clock.instant(), staffId));
        audit(AuditEvent.Action.CONSENT_GRANTED, customerId, staffId, type + " versao=" + version + " origem=" + source);
    }

    /** Idempotente: sem consentimento vigente, nada muda. */
    @Transactional
    public void revoke(UUID customerId, ConsentType type, AppointmentSource source, UUID staffId) {
        consents.findByCustomerIdAndTypeAndRevokedAtIsNull(customerId, type).ifPresent(c -> revoke(c, source, staffId));
    }

    /** Exclusão do cliente: nada mais fica vigente. */
    @Transactional
    public void revokeAll(UUID customerId, UUID staffId) {
        consents.findByCustomerIdAndRevokedAtIsNull(customerId).forEach(c -> revoke(c, AppointmentSource.PANEL, staffId));
    }

    private void revoke(CustomerConsent consent, AppointmentSource source, UUID staffId) {
        consent.revoke(clock.instant(), source, staffId);
        consents.saveAndFlush(consent);
        audit(AuditEvent.Action.CONSENT_REVOKED, consent.getCustomerId(), staffId,
                consent.getType() + " versao=" + consent.getTextVersion() + " origem=" + source);
    }

    /** Quem agiu: a equipe (sessão atual) ou o próprio cliente, que no /confirm ainda não tem sessão. */
    private void audit(AuditEvent.Action action, UUID customerId, UUID staffId, String detail) {
        if (staffId != null) audit.record(action, customerId, detail);
        else audit.record(action, customerId, Role.CUSTOMER, customerId, detail);
    }

    private static boolean active(List<ConsentView> history, ConsentType type) {
        return history.stream().anyMatch(c -> c.type() == type && c.revokedAt() == null);
    }
}
