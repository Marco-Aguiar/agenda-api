package com.agenda_api.notification;

import com.agenda_api.common.Json;
import com.agenda_api.common.PhoneNumbers;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * WhatsApp Cloud API (Meta). Atenção: mensagens enviadas pelo sistema fora da janela de 24h da conversa
 * (código de verificação, lembretes, aviso de bloqueio) exigem TEMPLATES aprovados pela Meta.
 * Aqui elas saem como texto livre, que só chega se o cliente falou com o número nas últimas 24h.
 * Antes de ir para produção, troque por mensagens de template.
 */
public class CloudWhatsAppClient implements WhatsAppClient {

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String token;
    private final String apiVersion;

    public CloudWhatsAppClient(String token, String apiVersion) {
        this.token = token;
        this.apiVersion = apiVersion;
    }

    @Override
    public void sendText(String phoneNumberId, String toE164, String text) {
        if (phoneNumberId == null || phoneNumberId.isBlank()) {
            throw new IllegalStateException("Estabelecimento sem 'whatsappPhoneId' configurado");
        }
        String body = "{\"messaging_product\":\"whatsapp\",\"to\":\"" + PhoneNumbers.digitsOnly(toE164)
                + "\",\"type\":\"text\",\"text\":{\"body\":\"" + Json.escape(text) + "\"}}";
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://graph.facebook.com/" + apiVersion + "/" + phoneNumberId + "/messages"))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 300) {
                throw new IllegalStateException("WhatsApp respondeu " + response.statusCode() + ": " + response.body());
            }
        } catch (IOException e) {
            throw new IllegalStateException("Falha ao chamar o WhatsApp", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Envio interrompido", e);
        }
    }
}
