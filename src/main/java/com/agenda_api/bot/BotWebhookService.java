package com.agenda_api.bot;

import com.agenda_api.common.Json;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.common.tenant.TenantLookup;
import com.agenda_api.notification.WhatsAppClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** Recebe o webhook do WhatsApp Cloud API, valida a assinatura e entrega cada mensagem ao BotService. */
@Service
public class BotWebhookService {

    private static final Logger log = LoggerFactory.getLogger(BotWebhookService.class);

    private final TenantLookup lookup;
    private final BotService bot;
    private final WhatsAppClient whatsApp;
    private final String verifyToken;
    private final String appSecret;

    public BotWebhookService(TenantLookup lookup, BotService bot, WhatsAppClient whatsApp,
                             @Value("${agenda.whatsapp.verify-token:}") String verifyToken,
                             @Value("${agenda.whatsapp.app-secret:}") String appSecret) {
        this.lookup = lookup;
        this.bot = bot;
        this.whatsApp = whatsApp;
        this.verifyToken = verifyToken;
        this.appSecret = appSecret;
    }

    /** Verificação inicial do webhook (GET) pela Meta. */
    public boolean verify(String mode, String token) {
        return "subscribe".equals(mode) && !verifyToken.isBlank() && verifyToken.equals(token);
    }

    public void process(String rawBody, String signatureHeader) {
        if (!appSecret.isBlank() && !validSignature(appSecret, rawBody, signatureHeader)) {
            throw ApiException.forbidden("Assinatura inválida");
        }
        Object root = Json.parse(rawBody);
        for (Object entry : list(Json.path(root, "entry"))) {
            for (Object change : list(Json.path(entry, "changes"))) {
                Object value = Json.path(change, "value");
                String phoneNumberId = text(Json.path(value, "metadata", "phone_number_id"));
                String profileName = text(Json.path(value, "contacts", 0, "profile", "name"));
                for (Object message : list(Json.path(value, "messages"))) {
                    String from = text(Json.path(message, "from"));
                    if (from == null || phoneNumberId == null) continue;
                    String body = "text".equals(text(Json.path(message, "type"))) ? text(Json.path(message, "text", "body")) : null;
                    handleOne(phoneNumberId, "+" + from, profileName, body);
                }
            }
        }
    }

    private void handleOne(String phoneNumberId, String phone, String profileName, String body) {
        UUID tenantId = lookup.byWhatsappPhoneId(phoneNumberId).orElse(null);
        if (tenantId == null) {
            log.warn("Mensagem para um número de WhatsApp não cadastrado: {}", phoneNumberId);
            return;
        }
        TenantContext.set(tenantId);
        try {
            for (String reply : bot.handle(phone, profileName, body == null ? "" : body)) {
                whatsApp.sendText(phoneNumberId, phone, reply);
            }
        } catch (RuntimeException e) {
            log.error("Falha ao processar mensagem do WhatsApp de {}", phone, e);
        } finally {
            TenantContext.clear();
        }
    }

    /** Confere o cabeçalho X-Hub-Signature-256 ("sha256=" + HMAC-SHA256 do corpo com o segredo do app). */
    static boolean validSignature(String secret, String body, String header) {
        if (header == null || !header.startsWith("sha256=")) return false;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String expected = HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
            return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                    header.substring(7).trim().toLowerCase().getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    private static List<?> list(Object value) {
        return value instanceof List<?> l ? l : List.of();
    }

    private static String text(Object value) {
        return value instanceof String s ? s : null;
    }
}
