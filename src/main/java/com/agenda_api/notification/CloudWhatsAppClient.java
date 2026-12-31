package com.agenda_api.notification;

import com.agenda_api.common.Json;
import com.agenda_api.common.PhoneNumbers;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;

/**
 * WhatsApp Cloud API (Meta). Cada envio leva o token e o número do estabelecimento: não há token global.
 *
 * Texto livre serve para responder dentro da janela de 24h. Mensagem iniciada
 * pelo sistema fora dessa janela deve usar sendTemplate com template aprovado.
 */
public class CloudWhatsAppClient {

    /** A Meta respondeu 401: o token do estabelecimento não vale mais. */
    public static class CredentialRejected extends IllegalStateException {
        CredentialRejected(String message) {
            super(message);
        }
    }

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final String graphUrl;
    private final String apiVersion;

    public CloudWhatsAppClient(String graphUrl, String apiVersion) {
        this.graphUrl = graphUrl;
        this.apiVersion = apiVersion;
    }

    public void sendText(String token, String phoneNumberId, String toE164, String text) {
        String body = "{\"messaging_product\":\"whatsapp\",\"to\":\"" + PhoneNumbers.digitsOnly(toE164)
                + "\",\"type\":\"text\",\"text\":{\"body\":\"" + Json.escape(text) + "\"}}";
        post(token, phoneNumberId, body);
    }

    public void sendTemplate(String token, String phoneNumberId, String toE164, String templateName,
                             String languageCode, List<String> parameters, boolean authentication) {
        post(token, phoneNumberId, templateBody(toE164, templateName, languageCode, parameters, authentication));
    }

    static String templateBody(String toE164, String templateName, String languageCode,
                               List<String> parameters, boolean authentication) {
        if (templateName == null || templateName.isBlank()) {
            throw new IllegalStateException("Template do WhatsApp não configurado");
        }
        if (languageCode == null || languageCode.isBlank()) {
            throw new IllegalStateException("Idioma do template do WhatsApp não configurado");
        }
        List<String> safeParameters = parameters == null ? List.of() : parameters;
        if (authentication && safeParameters.isEmpty()) {
            throw new IllegalStateException("Template de autenticação sem código");
        }

        String bodyParameters = safeParameters.stream()
                .map(parameter -> "{\"type\":\"text\",\"text\":\"" + Json.escape(parameter) + "\"}")
                .collect(Collectors.joining(","));

        StringBuilder components = new StringBuilder();
        if (!safeParameters.isEmpty()) {
            components.append("{\"type\":\"body\",\"parameters\":[")
                    .append(bodyParameters)
                    .append("]}");
        }
        if (authentication) {
            if (!components.isEmpty()) components.append(',');
            components.append("{\"type\":\"button\",\"sub_type\":\"url\",\"index\":\"0\",")
                    .append("\"parameters\":[{\"type\":\"text\",\"text\":\"")
                    .append(Json.escape(safeParameters.get(0)))
                    .append("\"}]}");
        }

        return "{\"messaging_product\":\"whatsapp\",\"to\":\"" + PhoneNumbers.digitsOnly(toE164)
                + "\",\"type\":\"template\",\"template\":{\"name\":\"" + Json.escape(templateName)
                + "\",\"language\":{\"code\":\"" + Json.escape(languageCode) + "\"}"
                + (components.isEmpty() ? "" : ",\"components\":[" + components + "]")
                + "}}";
    }

    private void post(String token, String phoneNumberId, String body) {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(graphUrl + "/" + apiVersion + "/" + phoneNumberId + "/messages"))
                .timeout(Duration.ofSeconds(5))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 401) {
                throw new CredentialRejected("WhatsApp recusou a credencial do estabelecimento (401)");
            }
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
