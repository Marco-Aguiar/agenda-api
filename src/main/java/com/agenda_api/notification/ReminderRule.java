package com.agenda_api.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** Quando enviar lembretes ao cliente: quantos minutos antes do atendimento e por qual canal. O dono configura. */
@Entity
@Table(name = "reminder_rules")
public class ReminderRule {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "minutes_before", nullable = false)
    private int minutesBefore;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NotificationChannel channel;

    protected ReminderRule() {}

    public ReminderRule(UUID tenantId, int minutesBefore, NotificationChannel channel) {
        this.tenantId = tenantId;
        this.minutesBefore = minutesBefore;
        this.channel = channel;
    }

    public UUID getId() { return id; }
    public int getMinutesBefore() { return minutesBefore; }
    public NotificationChannel getChannel() { return channel; }
}
