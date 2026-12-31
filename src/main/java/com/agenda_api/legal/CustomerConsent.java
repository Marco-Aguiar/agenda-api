package com.agenda_api.legal;

import com.agenda_api.appointment.AppointmentSource;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Consentimento de um cliente, com a versão do texto e a origem. Revogar não apaga: preenche revokedAt.
 * A origem usa os mesmos canais do agendamento (LINK, WHATSAPP, PANEL).
 */
@Entity
@Table(name = "customer_consents")
public class CustomerConsent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private ConsentType type;

    @Column(name = "text_version", nullable = false, updatable = false)
    private String textVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private AppointmentSource source;

    @Column(name = "granted_at", nullable = false, updatable = false)
    private Instant grantedAt;

    /** Usuário da equipe que registrou; nulo = o próprio cliente. */
    @Column(name = "granted_by", updatable = false)
    private UUID grantedBy;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "revoked_source")
    private AppointmentSource revokedSource;

    @Column(name = "revoked_by")
    private UUID revokedBy;

    protected CustomerConsent() {}

    public CustomerConsent(UUID tenantId, UUID customerId, ConsentType type, String textVersion,
                           AppointmentSource source, Instant grantedAt, UUID grantedBy) {
        this.tenantId = tenantId;
        this.customerId = customerId;
        this.type = type;
        this.textVersion = textVersion;
        this.source = source;
        this.grantedAt = grantedAt;
        this.grantedBy = grantedBy;
    }

    public UUID getId() { return id; }
    public UUID getCustomerId() { return customerId; }
    public ConsentType getType() { return type; }
    public String getTextVersion() { return textVersion; }
    public AppointmentSource getSource() { return source; }
    public Instant getGrantedAt() { return grantedAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public AppointmentSource getRevokedSource() { return revokedSource; }

    public void revoke(Instant at, AppointmentSource source, UUID by) {
        this.revokedAt = at;
        this.revokedSource = source;
        this.revokedBy = by;
    }
}
