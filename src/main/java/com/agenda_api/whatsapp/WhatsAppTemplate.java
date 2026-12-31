package com.agenda_api.whatsapp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Situação de um template necessário na WABA do estabelecimento. */
@Entity
@Table(name = "whatsapp_templates")
public class WhatsAppTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "template_key", nullable = false, updatable = false)
    private String templateKey;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String language;

    @Column(nullable = false)
    private String category;

    @Column(nullable = false)
    private String status;

    @Column(name = "meta_template_id")
    private String metaTemplateId;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "checked_at", nullable = false)
    private Instant checkedAt;

    protected WhatsAppTemplate() {}

    WhatsAppTemplate(UUID tenantId, String templateKey) {
        this.tenantId = tenantId;
        this.templateKey = templateKey;
    }

    void record(String name, String language, String category, String status, String metaTemplateId,
                String safeError, Instant now) {
        this.name = name;
        this.language = language;
        this.category = category;
        this.status = status;
        this.metaTemplateId = metaTemplateId;
        this.lastError = safeError;
        this.checkedAt = now;
    }

    public String getTemplateKey() { return templateKey; }
    public String getName() { return name; }
    public String getLanguage() { return language; }
    public String getCategory() { return category; }
    public String getStatus() { return status; }
    public String getLastError() { return lastError; }
    public Instant getCheckedAt() { return checkedAt; }
}
