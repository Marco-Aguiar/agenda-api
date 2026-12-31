package com.agenda_api.reactivation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Um contato manual de reativação: quem chamou o cliente e quando. */
@Entity
@Table(name = "reactivation_contacts")
public class ReactivationContact {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "contacted_by", nullable = false, updatable = false)
    private UUID contactedBy;

    @Column(name = "contacted_at", nullable = false, updatable = false)
    private Instant contactedAt;

    @Column(updatable = false)
    private String note;

    protected ReactivationContact() {}

    public ReactivationContact(UUID tenantId, UUID customerId, UUID contactedBy, Instant contactedAt, String note) {
        this.tenantId = tenantId;
        this.customerId = customerId;
        this.contactedBy = contactedBy;
        this.contactedAt = contactedAt;
        this.note = note;
    }

    public UUID getId() { return id; }
    public UUID getContactedBy() { return contactedBy; }
    public Instant getContactedAt() { return contactedAt; }
    public String getNote() { return note; }
}
