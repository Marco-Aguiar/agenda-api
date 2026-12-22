package com.agenda_api.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** Um serviço (corte, barba...) ou um combo (corte + barba), conforme kind. Tabela services. */
@Entity
@Table(name = "services")
public class CatalogItem {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ItemKind kind;

    @Column(nullable = false)
    private boolean active = true;

    protected CatalogItem() {}

    public CatalogItem(UUID tenantId, String name, ItemKind kind) {
        this.tenantId = tenantId;
        this.name = name;
        this.kind = kind;
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public ItemKind getKind() { return kind; }
    public boolean isActive() { return active; }

    public void setName(String name) { this.name = name; }
    public void setActive(boolean active) { this.active = active; }
}
