package com.agenda_api.notification;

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

/** Fila de envio (outbox). Notificações PANEL são o "sino" do painel. */
@Entity
@Table(name = "notifications")
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false)
    private String type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NotificationChannel channel;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NotificationStatus status = NotificationStatus.PENDING;

    @Column(name = "appointment_id")
    private UUID appointmentId;

    @Column(name = "recipient_customer_id")
    private UUID recipientCustomerId;

    @Column(name = "recipient_user_id")
    private UUID recipientUserId;

    private String message;

    @Column(name = "scheduled_for", nullable = false)
    private Instant scheduledFor;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "read_at")
    private Instant readAt;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    protected Notification() {}

    public Notification(UUID tenantId, String type, NotificationChannel channel, UUID appointmentId,
                        UUID recipientCustomerId, UUID recipientUserId, String message, Instant scheduledFor) {
        this.tenantId = tenantId;
        this.type = type;
        this.channel = channel;
        this.appointmentId = appointmentId;
        this.recipientCustomerId = recipientCustomerId;
        this.recipientUserId = recipientUserId;
        this.message = message;
        this.scheduledFor = scheduledFor;
    }

    public UUID getId() { return id; }
    public String getType() { return type; }
    public NotificationChannel getChannel() { return channel; }
    public NotificationStatus getStatus() { return status; }
    public UUID getAppointmentId() { return appointmentId; }
    public UUID getRecipientCustomerId() { return recipientCustomerId; }
    public UUID getRecipientUserId() { return recipientUserId; }
    public String getMessage() { return message; }
    public int getAttempts() { return attempts; }
    public Instant getReadAt() { return readAt; }
    public Instant getCreatedAt() { return createdAt; }

    public void markSent(Instant at) {
        this.status = NotificationStatus.SENT;
        this.sentAt = at;
    }

    public void markFailedAttempt(int maxAttempts) {
        this.attempts++;
        if (this.attempts >= maxAttempts) this.status = NotificationStatus.FAILED;
    }

    public void markRead(Instant at) {
        this.readAt = at;
    }
}
