package com.agenda_api.professional;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "professionals")
public class Professional {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "buffer_min", nullable = false)
    private int bufferMin;

    @Column(name = "slot_step_min", nullable = false)
    private int slotStepMin = 30;

    @Column(nullable = false)
    private boolean active = true;

    /** Percentual do profissional sobre o valor pago; o resto fica com a casa. */
    @Column(name = "commission_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal commissionPercent = BigDecimal.ZERO;

    protected Professional() {}

    public Professional(UUID tenantId, UUID userId, String displayName) {
        this.tenantId = tenantId;
        this.userId = userId;
        this.displayName = displayName;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getUserId() { return userId; }
    public String getDisplayName() { return displayName; }
    public int getBufferMin() { return bufferMin; }
    public int getSlotStepMin() { return slotStepMin; }
    public boolean isActive() { return active; }

    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public void setBufferMin(int bufferMin) { this.bufferMin = bufferMin; }
    public void setSlotStepMin(int slotStepMin) { this.slotStepMin = slotStepMin; }
    public BigDecimal getCommissionPercent() { return commissionPercent; }

    public void setActive(boolean active) { this.active = active; }
    public void setCommissionPercent(BigDecimal commissionPercent) { this.commissionPercent = commissionPercent; }
}
