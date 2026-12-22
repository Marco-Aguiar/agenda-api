package com.agenda_api.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.util.UUID;

/** Um serviço que faz parte de um combo. */
@Entity
@Table(name = "combo_items")
@IdClass(ComboItemId.class)
public class ComboItem {

    @Id
    @Column(name = "combo_id")
    private UUID comboId;

    @Id
    @Column(name = "service_id")
    private UUID serviceId;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    protected ComboItem() {}

    public ComboItem(UUID tenantId, UUID comboId, UUID serviceId) {
        this.tenantId = tenantId;
        this.comboId = comboId;
        this.serviceId = serviceId;
    }

    public UUID getComboId() { return comboId; }
    public UUID getServiceId() { return serviceId; }
}
