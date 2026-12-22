package com.agenda_api.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tenants")
public class Tenant {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String slug;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String timezone;

    @Column(name = "logo_url")
    private String logoUrl;

    @Column(name = "primary_color")
    private String primaryColor;

    @Column(name = "secondary_color")
    private String secondaryColor;

    @Column(name = "whatsapp_phone_id")
    private String whatsappPhoneId;

    private String address;

    private String phone;

    @Column(name = "min_cancel_notice_min", nullable = false)
    private int minCancelNoticeMin;

    @Column(name = "auto_complete_hours", nullable = false)
    private int autoCompleteHours;

    @Column(name = "trial_ends_at")
    private Instant trialEndsAt;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    protected Tenant() {}

    public Tenant(UUID id, String slug, String name) {
        this.id = id;
        this.slug = slug;
        this.name = name;
        this.timezone = "America/Sao_Paulo";
        this.minCancelNoticeMin = 120;
        this.autoCompleteHours = 12;
    }

    public UUID getId() { return id; }
    public String getSlug() { return slug; }
    public String getName() { return name; }
    public String getTimezone() { return timezone; }
    public String getLogoUrl() { return logoUrl; }
    public String getPrimaryColor() { return primaryColor; }
    public String getSecondaryColor() { return secondaryColor; }
    public String getWhatsappPhoneId() { return whatsappPhoneId; }
    public String getAddress() { return address; }
    public String getPhone() { return phone; }
    public int getMinCancelNoticeMin() { return minCancelNoticeMin; }
    public int getAutoCompleteHours() { return autoCompleteHours; }
    public Instant getTrialEndsAt() { return trialEndsAt; }

    public void setName(String name) { this.name = name; }
    public void setLogoUrl(String logoUrl) { this.logoUrl = logoUrl; }
    public void setPrimaryColor(String primaryColor) { this.primaryColor = primaryColor; }
    public void setSecondaryColor(String secondaryColor) { this.secondaryColor = secondaryColor; }
    public void setWhatsappPhoneId(String whatsappPhoneId) { this.whatsappPhoneId = whatsappPhoneId; }
    public void setAddress(String address) { this.address = address; }
    public void setPhone(String phone) { this.phone = phone; }
    public void setMinCancelNoticeMin(int minCancelNoticeMin) { this.minCancelNoticeMin = minCancelNoticeMin; }
    public void setAutoCompleteHours(int autoCompleteHours) { this.autoCompleteHours = autoCompleteHours; }
}
