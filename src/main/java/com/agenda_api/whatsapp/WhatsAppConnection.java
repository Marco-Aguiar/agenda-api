package com.agenda_api.whatsapp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Conexão do WhatsApp Business de um estabelecimento. Token e PIN só existem aqui cifrados. */
@Entity
@Table(name = "whatsapp_connections")
public class WhatsAppConnection {

    public enum Status { CONNECTED, ERROR, DISCONNECTED }

    /** Por onde a credencial vigente entrou. O resto (envio, webhook, templates, bot) é igual nos dois. */
    public enum Source { EMBEDDED_SIGNUP, MANUAL }

    @Id
    @Column(name = "tenant_id")
    private UUID tenantId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.ERROR;

    @Column(nullable = false)
    private boolean simulated;

    @Column(name = "waba_id")
    private String wabaId;

    @Column(name = "phone_number_id")
    private String phoneNumberId;

    @Column(name = "display_phone_number")
    private String displayPhoneNumber;

    @Column(name = "business_id")
    private String businessId;

    @Column(name = "access_token_enc")
    private String accessTokenEnc;

    @Column(name = "registration_pin_enc")
    private String registrationPinEnc;

    private String scopes;

    @Column(name = "phone_registered_at")
    private Instant phoneRegisteredAt;

    @Column(name = "connected_by")
    private UUID connectedBy;

    @Column(name = "connected_at")
    private Instant connectedAt;

    @Column(name = "disconnected_at")
    private Instant disconnectedAt;

    @Column(name = "last_error")
    private String lastError;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Source source = Source.EMBEDDED_SIGNUP;

    @Column(name = "imported_by")
    private UUID importedBy;

    @Column(name = "imported_at")
    private Instant importedAt;

    @Column(name = "webhook_subscribed_at")
    private Instant webhookSubscribedAt;

    @Column(name = "webhook_error")
    private String webhookError;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected WhatsAppConnection() {}

    WhatsAppConnection(UUID tenantId) {
        this.tenantId = tenantId;
    }

    /** Nova tentativa de conexão. Trocar de número descarta o registro e o PIN do número anterior. */
    void target(String wabaId, String phoneNumberId, String businessId, String accessTokenEnc, boolean simulated,
                Source source) {
        if (!phoneNumberId.equals(this.phoneNumberId)) {
            this.phoneRegisteredAt = null;
            this.registrationPinEnc = null;
            this.displayPhoneNumber = null;
        }
        this.wabaId = wabaId;
        this.phoneNumberId = phoneNumberId;
        this.businessId = businessId;
        this.accessTokenEnc = accessTokenEnc;
        this.simulated = simulated;
        this.scopes = null;
        this.source = source;
        if (source != Source.MANUAL) {
            this.importedBy = null;
            this.importedAt = null;
        }
    }

    /** Importação manual: quem informou a credencial e quando. Chamar depois de target. */
    void imported(UUID by, Instant now, String informedDisplayPhoneNumber) {
        this.importedBy = by;
        this.importedAt = now;
        if (informedDisplayPhoneNumber != null) this.displayPhoneNumber = informedDisplayPhoneNumber;
    }

    /** Assinatura do webhook da WABA: a data se deu certo, ou o erro (já sem segredo) se não deu. */
    void webhook(Instant subscribedAt, String safeError) {
        this.webhookSubscribedAt = subscribedAt;
        this.webhookError = cut(safeError);
    }

    void connected(UUID by, Instant now) {
        this.status = Status.CONNECTED;
        this.connectedBy = by;
        this.connectedAt = now;
        this.disconnectedAt = null;
        this.lastError = null;
        this.updatedAt = now;
    }

    void failed(String safeError, Instant now) {
        this.status = Status.ERROR;
        this.lastError = cut(safeError);
        this.updatedAt = now;
    }

    /** Revogação local: apaga token e PIN. Os ids ficam para o dono saber o que estava conectado. */
    void disconnected(Instant now) {
        this.status = Status.DISCONNECTED;
        this.accessTokenEnc = null;
        this.registrationPinEnc = null;
        this.disconnectedAt = now;
        this.lastError = null;
        this.webhookSubscribedAt = null;
        this.webhookError = null;
        this.updatedAt = now;
    }

    private static String cut(String text) {
        return text != null && text.length() > 300 ? text.substring(0, 300) : text;
    }

    void setDisplayPhoneNumber(String displayPhoneNumber) { this.displayPhoneNumber = displayPhoneNumber; }
    void setRegistrationPinEnc(String registrationPinEnc) { this.registrationPinEnc = registrationPinEnc; }
    void setPhoneRegisteredAt(Instant phoneRegisteredAt) { this.phoneRegisteredAt = phoneRegisteredAt; }
    void setScopes(String scopes) { this.scopes = scopes; }

    public Status getStatus() { return status; }
    public boolean isSimulated() { return simulated; }
    public String getWabaId() { return wabaId; }
    public String getPhoneNumberId() { return phoneNumberId; }
    public String getDisplayPhoneNumber() { return displayPhoneNumber; }
    public String getBusinessId() { return businessId; }
    public String getScopes() { return scopes; }
    public Instant getPhoneRegisteredAt() { return phoneRegisteredAt; }
    public Instant getConnectedAt() { return connectedAt; }
    public Instant getDisconnectedAt() { return disconnectedAt; }
    public String getLastError() { return lastError; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Source getSource() { return source; }
    public UUID getImportedBy() { return importedBy; }
    public Instant getImportedAt() { return importedAt; }
    public Instant getWebhookSubscribedAt() { return webhookSubscribedAt; }
    public String getWebhookError() { return webhookError; }
    String getAccessTokenEnc() { return accessTokenEnc; }
    String getRegistrationPinEnc() { return registrationPinEnc; }
}
