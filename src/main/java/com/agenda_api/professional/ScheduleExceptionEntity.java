package com.agenda_api.professional;

import com.agenda_api.scheduling.ProfessionalAgenda.ExceptionKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.util.UUID;

/** Folga (OFF) ou dia trabalhado fora do padrão, como um feriado (WORK). */
@Entity
@Table(name = "schedule_exceptions")
public class ScheduleExceptionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "professional_id", nullable = false, updatable = false)
    private UUID professionalId;

    @Column(nullable = false)
    private LocalDate day;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ExceptionKind kind;

    @Column(name = "start_min")
    private Integer startMin;

    @Column(name = "end_min")
    private Integer endMin;

    protected ScheduleExceptionEntity() {}

    public ScheduleExceptionEntity(UUID tenantId, UUID professionalId, LocalDate day, ExceptionKind kind,
                                   Integer startMin, Integer endMin) {
        this.tenantId = tenantId;
        this.professionalId = professionalId;
        this.day = day;
        this.kind = kind;
        this.startMin = startMin;
        this.endMin = endMin;
    }

    public UUID getId() { return id; }
    public UUID getProfessionalId() { return professionalId; }
    public LocalDate getDay() { return day; }
    public ExceptionKind getKind() { return kind; }
    public Integer getStartMin() { return startMin; }
    public Integer getEndMin() { return endMin; }
}
