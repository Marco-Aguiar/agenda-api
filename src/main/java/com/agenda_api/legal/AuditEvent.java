package com.agenda_api.legal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.agenda_api.auth.Role;

import java.time.Instant;
import java.util.UUID;

/** Trilha de auditoria LGPD. O banco recusa UPDATE e DELETE nesta tabela. */
@Entity
@Table(name = "audit_events")
public class AuditEvent {

    public enum Action { TERMS_ACCEPTED, CONSENT_GRANTED, CONSENT_REVOKED, CUSTOMER_EXPORTED, CUSTOMER_ANONYMIZED }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Action action;

    @Column(name = "actor_id", nullable = false, updatable = false)
    private UUID actorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "actor_role", nullable = false, updatable = false)
    private Role actorRole;

    @Column(name = "customer_id", updatable = false)
    private UUID customerId;

    @Column(updatable = false)
    private String detail;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AuditEvent() {}

    public AuditEvent(UUID tenantId, Action action, UUID actorId, Role actorRole, UUID customerId, String detail,
                      Instant createdAt) {
        this.tenantId = tenantId;
        this.action = action;
        this.actorId = actorId;
        this.actorRole = actorRole;
        this.customerId = customerId;
        this.detail = detail;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public Action getAction() { return action; }
    public UUID getActorId() { return actorId; }
    public Role getActorRole() { return actorRole; }
    public UUID getCustomerId() { return customerId; }
    public String getDetail() { return detail; }
    public Instant getCreatedAt() { return createdAt; }
}
