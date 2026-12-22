package com.agenda_api.professional;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.util.UUID;

/** Duração e preço de um serviço ou combo para um profissional específico. Tabela professional_services. */
@Entity
@Table(name = "professional_services")
@IdClass(ServiceOfferId.class)
public class ServiceOffer {

    @Id
    @Column(name = "professional_id")
    private UUID professionalId;

    @Id
    @Column(name = "service_id")
    private UUID serviceId;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "duration_min", nullable = false)
    private int durationMin;

    @Column(name = "price_cents", nullable = false)
    private int priceCents;

    @Column(nullable = false)
    private boolean active = true;

    protected ServiceOffer() {}

    public ServiceOffer(UUID tenantId, UUID professionalId, UUID serviceId, int durationMin, int priceCents,
                        boolean active) {
        this.tenantId = tenantId;
        this.professionalId = professionalId;
        this.serviceId = serviceId;
        this.durationMin = durationMin;
        this.priceCents = priceCents;
        this.active = active;
    }

    public UUID getProfessionalId() { return professionalId; }
    public UUID getServiceId() { return serviceId; }
    public int getDurationMin() { return durationMin; }
    public int getPriceCents() { return priceCents; }
    public boolean isActive() { return active; }
}
