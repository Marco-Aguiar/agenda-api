package com.agenda_api.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** Quando enviar lembretes ao cliente: quantos minutos antes do atendimento. O dono configura. */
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

    protected ReminderRule() {}

    public ReminderRule(UUID tenantId, int minutesBefore) {
        this.tenantId = tenantId;
        this.minutesBefore = minutesBefore;
    }

    public UUID getId() { return id; }
    public int getMinutesBefore() { return minutesBefore; }
}
