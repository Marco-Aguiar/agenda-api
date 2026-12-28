package com.agenda_api.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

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

    @Column(name = "template_name")
    private String templateName;

    @Column(name = "template_language")
    private String templateLanguage;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "template_parameters", columnDefinition = "jsonb")
    private String templateParameters;

    @Column(name = "template_authentication", nullable = false)
    private boolean templateAuthentication;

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
        this(tenantId, type, channel, appointmentId, recipientCustomerId, recipientUserId,
                message, scheduledFor, null, null, null, false);
    }

    public Notification(UUID tenantId, String type, NotificationChannel channel, UUID appointmentId,
                        UUID recipientCustomerId, UUID recipientUserId, String message, Instant scheduledFor,
                        String templateName, String templateLanguage, String templateParameters,
                        boolean templateAuthentication) {
        this.tenantId = tenantId;
        this.type = type;
        this.channel = channel;
        this.appointmentId = appointmentId;
        this.recipientCustomerId = recipientCustomerId;
        this.recipientUserId = recipientUserId;
        this.message = message;
        this.scheduledFor = scheduledFor;
        this.templateName = templateName;
        this.templateLanguage = templateLanguage;
        this.templateParameters = templateParameters;
        this.templateAuthentication = templateAuthentication;
    }

    public UUID getId() { return id; }
    public String getType() { return type; }
    public NotificationChannel getChannel() { return channel; }
    public NotificationStatus getStatus() { return status; }
    public UUID getAppointmentId() { return appointmentId; }
    public UUID getRecipientCustomerId() { return recipientCustomerId; }
    public UUID getRecipientUserId() { return recipientUserId; }
    public String getMessage() { return message; }
    public String getTemplateName() { return templateName; }
    public String getTemplateLanguage() { return templateLanguage; }
    public String getTemplateParameters() { return templateParameters; }
    public boolean isTemplateAuthentication() { return templateAuthentication; }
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