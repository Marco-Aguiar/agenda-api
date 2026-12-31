package com.agenda_api.professional;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Declaração de que o profissional usa somente a agenda interna. Revogar preenche revoked_*, não apaga. */
@Entity
@Table(name = "professional_agenda_declarations")
public class AgendaDeclaration {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "professional_id", nullable = false, updatable = false)
    private UUID professionalId;

    @Column(name = "declared_by", nullable = false, updatable = false)
    private UUID declaredBy;

    @Column(name = "declared_at", nullable = false, updatable = false)
    private Instant declaredAt;

    @Column(name = "revoked_by")
    private UUID revokedBy;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revoked_reason")
    private String revokedReason;

    protected AgendaDeclaration() {}

    public AgendaDeclaration(UUID tenantId, UUID professionalId, UUID declaredBy, Instant declaredAt) {
        this.tenantId = tenantId;
        this.professionalId = professionalId;
        this.declaredBy = declaredBy;
        this.declaredAt = declaredAt;
    }

    /** reason: REVOKED (alguém revogou) ou GOOGLE_CONNECTED (o Google passou a ser a fonte). */
    public void revoke(UUID by, Instant at, String reason) {
        this.revokedBy = by;
        this.revokedAt = at;
        this.revokedReason = reason;
    }

    public UUID getProfessionalId() { return professionalId; }
    public UUID getDeclaredBy() { return declaredBy; }
    public Instant getDeclaredAt() { return declaredAt; }
}
