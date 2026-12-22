package com.agenda_api.professional;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** Janela semanal de trabalho do profissional. weekday: 0 = domingo ... 6 = sábado. */
@Entity
@Table(name = "work_windows")
public class WorkWindowEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "professional_id", nullable = false, updatable = false)
    private UUID professionalId;

    @Column(nullable = false)
    private short weekday;

    @Column(name = "start_min", nullable = false)
    private int startMin;

    @Column(name = "end_min", nullable = false)
    private int endMin;

    protected WorkWindowEntity() {}

    public WorkWindowEntity(UUID tenantId, UUID professionalId, int weekday, int startMin, int endMin) {
        this.tenantId = tenantId;
        this.professionalId = professionalId;
        this.weekday = (short) weekday;
        this.startMin = startMin;
        this.endMin = endMin;
    }

    public UUID getProfessionalId() { return professionalId; }
    public int getWeekday() { return weekday; }
    public int getStartMin() { return startMin; }
    public int getEndMin() { return endMin; }
}
