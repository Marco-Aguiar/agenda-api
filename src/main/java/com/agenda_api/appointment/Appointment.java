package com.agenda_api.appointment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * endAt = início + duração do serviço + intervalo do profissional. A coluna "period" da tabela é gerada
 * pelo banco a partir de start_at e end_at, e a constraint de exclusão impede sobreposição.
 */
@Entity
@Table(name = "appointments")
public class Appointment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "professional_id", nullable = false, updatable = false)
    private UUID professionalId;

    @Column(name = "service_id", nullable = false, updatable = false)
    private UUID serviceId;

    @Column(name = "start_at", nullable = false, updatable = false)
    private Instant startAt;

    @Column(name = "end_at", nullable = false, updatable = false)
    private Instant endAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AppointmentStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private AppointmentSource source;

    @Column(name = "duration_min", nullable = false, updatable = false)
    private int durationMin;

    @Column(name = "price_cents", nullable = false, updatable = false)
    private int priceCents;

    @Column(name = "hold_expires_at")
    private Instant holdExpiresAt;

    @Column(name = "counts_as_absence", nullable = false)
    private boolean countsAsAbsence;

    @Column(name = "rescheduled_from")
    private UUID rescheduledFrom;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    /** O cliente não escolheu profissional: quem atende foi definido pela fila do rodízio. */
    @Column(name = "via_rotation", nullable = false, updatable = false)
    private boolean viaRotation;

    /** Quando este agendamento, já confirmado, avançou o contador do rodízio. Nunca é limpo. */
    @Column(name = "rotation_counted_at")
    private Instant rotationCountedAt;

    @Column(name = "google_event_id")
    private String googleEventId;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Appointment() {}

    public Appointment(UUID tenantId, UUID customerId, UUID professionalId, UUID serviceId, Instant startAt,
                       Instant endAt, AppointmentStatus status, AppointmentSource source, int durationMin,
                       int priceCents) {
        this.tenantId = tenantId;
        this.customerId = customerId;
        this.professionalId = professionalId;
        this.serviceId = serviceId;
        this.startAt = startAt;
        this.endAt = endAt;
        this.status = status;
        this.source = source;
        this.durationMin = durationMin;
        this.priceCents = priceCents;
    }

    @PrePersist
    void onCreate() {
        if (updatedAt == null) updatedAt = Instant.now();
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getCustomerId() { return customerId; }
    public UUID getProfessionalId() { return professionalId; }
    public UUID getServiceId() { return serviceId; }
    public Instant getStartAt() { return startAt; }
    public Instant getEndAt() { return endAt; }
    public AppointmentStatus getStatus() { return status; }
    public AppointmentSource getSource() { return source; }
    public int getDurationMin() { return durationMin; }
    public int getPriceCents() { return priceCents; }
    public Instant getHoldExpiresAt() { return holdExpiresAt; }
    public boolean isCountsAsAbsence() { return countsAsAbsence; }
    public UUID getRescheduledFrom() { return rescheduledFrom; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public boolean isViaRotation() { return viaRotation; }
    public Instant getRotationCountedAt() { return rotationCountedAt; }
    public void setViaRotation(boolean viaRotation) { this.viaRotation = viaRotation; }
    public void markRotationCounted(Instant now) { this.rotationCountedAt = now; }

    public String getGoogleEventId() { return googleEventId; }
    public void setGoogleEventId(String googleEventId) { this.googleEventId = googleEventId; }
    public void setHoldExpiresAt(Instant holdExpiresAt) { this.holdExpiresAt = holdExpiresAt; }
    public void setRescheduledFrom(UUID rescheduledFrom) { this.rescheduledFrom = rescheduledFrom; }

    /** Reserva vira agendamento confirmado. */
    public void confirm(Instant now) {
        this.status = AppointmentStatus.CONFIRMED;
        this.holdExpiresAt = null;
        this.updatedAt = now;
    }

    public void complete(Instant now) {
        this.status = AppointmentStatus.COMPLETED;
        this.updatedAt = now;
    }

    public void markNoShow(Instant now) {
        this.status = AppointmentStatus.NO_SHOW;
        this.countsAsAbsence = true;
        this.updatedAt = now;
    }

    public void cancel(Instant now, boolean countsAsAbsence) {
        this.status = AppointmentStatus.CANCELLED;
        this.cancelledAt = now;
        this.countsAsAbsence = countsAsAbsence;
        this.updatedAt = now;
    }

    public void markRescheduled(Instant now, boolean countsAsAbsence) {
        this.status = AppointmentStatus.RESCHEDULED;
        this.countsAsAbsence = countsAsAbsence;
        this.updatedAt = now;
    }
}