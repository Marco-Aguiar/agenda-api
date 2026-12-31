package com.agenda_api.customer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "customers")
public class Customer {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false)
    private String name;

    private String email;

    /** Nulo só no cliente anonimizado. */
    private String phone;

    @Column(name = "phone_verified_at")
    private Instant phoneVerifiedAt;

    @Column(name = "absence_count", nullable = false)
    private int absenceCount;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    /** Pediu para não ser chamado em reativação. Nulo = pode ser chamado. */
    @Column(name = "reactivation_opt_out_at")
    private Instant reactivationOptOutAt;

    @Column(name = "reactivation_opt_out_by")
    private UUID reactivationOptOutBy;

    /** Excluído a pedido (LGPD): dados pessoais removidos, histórico financeiro preservado. */
    @Column(name = "anonymized_at")
    private Instant anonymizedAt;

    protected Customer() {}

    public Customer(UUID tenantId, String name, String email, String phone) {
        this.tenantId = tenantId;
        this.name = name;
        this.email = email;
        this.phone = phone;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public String getName() { return name; }
    public String getEmail() { return email; }
    public String getPhone() { return phone; }
    public Instant getPhoneVerifiedAt() { return phoneVerifiedAt; }
    public int getAbsenceCount() { return absenceCount; }
    public Instant getCreatedAt() { return createdAt; }

    public void setName(String name) { this.name = name; }
    public void setEmail(String email) { this.email = email; }
    public void markPhoneVerified(Instant at) { this.phoneVerifiedAt = at; }
    public void addAbsence() { this.absenceCount++; }

    public Instant getReactivationOptOutAt() { return reactivationOptOutAt; }
    public UUID getReactivationOptOutBy() { return reactivationOptOutBy; }

    public Instant getAnonymizedAt() { return anonymizedAt; }

    public void anonymize(Instant at) {
        this.name = "Cliente removido";
        this.email = null;
        this.phone = null;
        this.phoneVerifiedAt = null;
        this.anonymizedAt = at;
    }

    public void setReactivationOptOut(Instant at, UUID by) {
        this.reactivationOptOutAt = at;
        this.reactivationOptOutBy = by;
    }
}
