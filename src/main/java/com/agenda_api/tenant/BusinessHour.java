package com.agenda_api.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "business_hours")
public class BusinessHour {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false)
    private short weekday;

    @Column(name = "open_min", nullable = false)
    private int openMin;

    @Column(name = "close_min", nullable = false)
    private int closeMin;

    protected BusinessHour() {}

    public BusinessHour(UUID tenantId, int weekday, int openMin, int closeMin) {
        this.tenantId = tenantId;
        this.weekday = (short) weekday;
        this.openMin = openMin;
        this.closeMin = closeMin;
    }

    public int getWeekday() { return weekday; }
    public int getOpenMin() { return openMin; }
    public int getCloseMin() { return closeMin; }
}
