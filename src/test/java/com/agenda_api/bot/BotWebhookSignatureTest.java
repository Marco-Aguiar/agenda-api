package com.agenda_api.bot;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BotWebhookSignatureTest {

    static String sign(String secret, String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void assinaturaCorretaEhAceita() throws Exception {
        String body = "{\"entry\":[]}";
        assertTrue(BotWebhookService.validSignature("segredo", body, sign("segredo", body)));
    }

    @Test
    void corpoOuSegredoDiferenteSaoRejeitados() throws Exception {
        String body = "{\"entry\":[]}";
        assertFalse(BotWebhookService.validSignature("segredo", body + " ", sign("segredo", body)));
        assertFalse(BotWebhookService.validSignature("outro", body, sign("segredo", body)));
    }

    @Test
    void cabecalhoAusenteOuMalFormadoEhRejeitado() {
        assertFalse(BotWebhookService.validSignature("segredo", "{}", null));
        assertFalse(BotWebhookService.validSignature("segredo", "{}", "abc"));
        assertFalse(BotWebhookService.validSignature("segredo", "{}", "sha256="));
    }
}
