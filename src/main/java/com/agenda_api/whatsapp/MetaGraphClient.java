package com.agenda_api.whatsapp;

import com.agenda_api.common.Json;
import com.agenda_api.common.LogMask;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Chamadas à Graph API do fluxo de Embedded Signup (tech provider): troca do código, assinatura do webhook
 * da WABA, registro do número e templates. Erros viram MetaException, cuja mensagem nunca leva URL, código,
 * segredo nem token: pode ir para o log, para o banco e para a resposta.
 */
@Component
public class MetaGraphClient {

    public static class MetaException extends RuntimeException {
        public MetaException(String safeMessage) {
            super(safeMessage);
        }
    }

    public record RemoteTemplate(String id, String status) {}

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final MetaConfig config;

    public MetaGraphClient(MetaConfig config) {
        this.config = config;
    }

    /** Código temporário do Embedded Signup -> token de negócio do cliente. */
    public String exchangeCode(String code) {
        Object response = call("GET", "/oauth/access_token?client_id=" + enc(config.appId())
                + "&client_secret=" + enc(config.appSecret()) + "&code=" + enc(code), null, null);
        if (!(Json.path(response, "access_token") instanceof String token) || token.isBlank()) {
            throw new MetaException("A Meta não devolveu o token de acesso");
        }
        return token;
    }

    /** Permissões concedidas ao token, segundo a Meta. */
    public List<String> scopes(String token) {
        Object response = call("GET", "/debug_token?input_token=" + enc(token) + "&access_token="
                + enc(config.appId() + "|" + config.appSecret()), null, null);
        return Json.path(response, "data", "scopes") instanceof List<?> scopes
                ? scopes.stream().map(String::valueOf).toList() : List.of();
    }

    /** Idempotente na Meta: assinar de novo não duplica nada. */
    public void subscribeApp(String wabaId, String token) {
        call("POST", "/" + wabaId + "/subscribed_apps", token, "");
    }

    /**
     * Confere que o número pertence à WABA informada e devolve o número de exibição (pode vir nulo).
     * shortcut: lê só os 100 primeiros números da WABA, paginar se algum cliente passar disso.
     */
    public String displayPhoneNumber(String wabaId, String phoneNumberId, String token) {
        Object response = call("GET", "/" + wabaId + "/phone_numbers?fields=id,display_phone_number&limit=100", token, null);
        if (Json.path(response, "data") instanceof List<?> numbers) {
            for (Object number : numbers) {
                if (phoneNumberId.equals(Json.path(number, "id"))) {
                    return Json.path(number, "display_phone_number") instanceof String display ? display : null;
                }
            }
        }
        throw new MetaException("O número informado não pertence a esta conta do WhatsApp Business");
    }

    /** O PIN passa a ser o da verificação em duas etapas do número. */
    public void registerPhone(String phoneNumberId, String token, String pin) {
        call("POST", "/" + phoneNumberId + "/register", token,
                "{\"messaging_product\":\"whatsapp\",\"pin\":\"" + Json.escape(pin) + "\"}");
    }

    /**
     * Templates da WABA, por "nome|idioma".
     * shortcut: lê só os 250 primeiros, paginar se uma WABA passar disso.
     */
    public Map<String, RemoteTemplate> templates(String wabaId, String token) {
        Object response = call("GET", "/" + wabaId + "/message_templates?fields=id,name,language,status&limit=250", token, null);
        Map<String, RemoteTemplate> out = new LinkedHashMap<>();
        if (Json.path(response, "data") instanceof List<?> templates) {
            for (Object t : templates) {
                out.put(Json.path(t, "name") + "|" + Json.path(t, "language"),
                        new RemoteTemplate(text(Json.path(t, "id")), text(Json.path(t, "status"))));
            }
        }
        return out;
    }

    public RemoteTemplate createTemplate(String wabaId, String token, String body) {
        Object response = call("POST", "/" + wabaId + "/message_templates", token, body);
        String status = text(Json.path(response, "status"));
        return new RemoteTemplate(text(Json.path(response, "id")), status == null ? "PENDING" : status);
    }

    private Object call(String method, String pathAndQuery, String bearer, String body) {
        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create(config.graphUrl() + "/" + config.apiVersion() + pathAndQuery))
                .timeout(Duration.ofSeconds(10))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (bearer != null) request.header("Authorization", "Bearer " + bearer);
        if (body != null && !body.isEmpty()) request.header("Content-Type", "application/json");
        HttpResponse<String> response;
        try {
            response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new MetaException("Falha de comunicação com a Meta"); // sem a causa: ela pode citar a URL
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MetaException("Chamada à Meta interrompida");
        }
        Object parsed;
        try {
            parsed = Json.parse(response.body());
        } catch (RuntimeException e) {
            parsed = null;
        }
        if (response.statusCode() >= 300 || Json.path(parsed, "error") != null) {
            String detail = text(Json.path(parsed, "error", "message"));
            Object code = Json.path(parsed, "error", "code");
            String message = "HTTP " + response.statusCode() + (code == null ? "" : ", código " + code)
                    + (detail == null ? "" : ": " + LogMask.scrub(detail));
            throw new MetaException(message.length() > 240 ? message.substring(0, 240) : message);
        }
        return parsed;
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
