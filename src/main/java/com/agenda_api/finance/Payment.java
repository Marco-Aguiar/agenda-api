package com.agenda_api.finance;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Pagamento confirmado de um atendimento, com o snapshot da comissão. Imutável: uma correção marca
 * esta linha como substituída (supersededAt) e grava outra. Vigente = supersededAt nulo.
 */
@Entity
@Table(name = "appointment_payments")
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "appointment_id", nullable = false, updatable = false)
    private UUID appointmentId;

    @Column(name = "professional_id", nullable = false, updatable = false)
    private UUID professionalId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "service_at", nullable = false, updatable = false)
    private Instant serviceAt;

    @Column(name = "paid_cents", nullable = false, updatable = false)
    private int paidCents;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private PaymentMethod method;

    @Column(name = "commission_percent", nullable = false, updatable = false, precision = 5, scale = 2)
    private BigDecimal commissionPercent;

    @Column(name = "professional_cents", nullable = false, updatable = false)
    private int professionalCents;

    @Column(name = "house_cents", nullable = false, updatable = false)
    private int houseCents;

    @Column(name = "recorded_by", nullable = false, updatable = false)
    private UUID recordedBy;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    @Column(name = "superseded_at")
    private Instant supersededAt;

    protected Payment() {}

    public Payment(UUID tenantId, UUID appointmentId, UUID professionalId, UUID customerId, Instant serviceAt,
                   int paidCents, PaymentMethod method, BigDecimal commissionPercent, UUID recordedBy,
                   Instant recordedAt) {
        Commission split = Commission.split(paidCents, commissionPercent);
        this.tenantId = tenantId;
        this.appointmentId = appointmentId;
        this.professionalId = professionalId;
        this.customerId = customerId;
        this.serviceAt = serviceAt;
        this.paidCents = paidCents;
        this.method = method;
        this.commissionPercent = commissionPercent;
        this.professionalCents = split.professionalCents();
        this.houseCents = split.houseCents();
        this.recordedBy = recordedBy;
        this.recordedAt = recordedAt;
    }

    public void supersede(Instant now) {
        this.supersededAt = now;
    }

    public UUID getId() { return id; }
    public UUID getAppointmentId() { return appointmentId; }
    public UUID getProfessionalId() { return professionalId; }
    public UUID getCustomerId() { return customerId; }
    public Instant getServiceAt() { return serviceAt; }
    public int getPaidCents() { return paidCents; }
    public PaymentMethod getMethod() { return method; }
    public BigDecimal getCommissionPercent() { return commissionPercent; }
    public int getProfessionalCents() { return professionalCents; }
    public int getHouseCents() { return houseCents; }
    public UUID getRecordedBy() { return recordedBy; }
    public Instant getRecordedAt() { return recordedAt; }
    public Instant getSupersededAt() { return supersededAt; }
}
