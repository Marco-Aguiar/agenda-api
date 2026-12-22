package com.agenda_api.customer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Histórico de bloqueios. O bloqueio ativo é o que tem unblocked_at nulo. */
@Entity
@Table(name = "customer_blocks")
public class CustomerBlock {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "blocked_by", nullable = false, updatable = false)
    private UUID blockedBy;

    @Column(name = "blocked_at", insertable = false, updatable = false)
    private Instant blockedAt;

    @Column(name = "unblocked_by")
    private UUID unblockedBy;

    @Column(name = "unblocked_at")
    private Instant unblockedAt;

    protected CustomerBlock() {}

    public CustomerBlock(UUID tenantId, UUID customerId, UUID blockedBy) {
        this.tenantId = tenantId;
        this.customerId = customerId;
        this.blockedBy = blockedBy;
    }

    public UUID getCustomerId() { return customerId; }

    public void unblock(UUID userId, Instant at) {
        this.unblockedBy = userId;
        this.unblockedAt = at;
    }
}
