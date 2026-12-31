package com.agenda_api.legal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** O dono aceitou uma versão dos termos de uso e da política de privacidade. */
@Entity
@Table(name = "terms_acceptances")
public class TermsAcceptance {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "terms_version", nullable = false, updatable = false)
    private String termsVersion;

    @Column(name = "privacy_version", nullable = false, updatable = false)
    private String privacyVersion;

    @Column(name = "accepted_at", nullable = false, updatable = false)
    private Instant acceptedAt;

    protected TermsAcceptance() {}

    public TermsAcceptance(UUID tenantId, UUID userId, String termsVersion, String privacyVersion, Instant acceptedAt) {
        this.tenantId = tenantId;
        this.userId = userId;
        this.termsVersion = termsVersion;
        this.privacyVersion = privacyVersion;
        this.acceptedAt = acceptedAt;
    }

    public Instant getAcceptedAt() { return acceptedAt; }
}
