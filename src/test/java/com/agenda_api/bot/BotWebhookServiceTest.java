package com.agenda_api.bot;

import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantLookup;
import com.agenda_api.notification.WhatsAppClient;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BotWebhookServiceTest {

    private static final String SECRET = "app-secret-de-teste";
    private static final String BODY = """
            {"entry":[{"changes":[{"value":{
              "metadata":{"phone_number_id":"123456"},
              "contacts":[{"profile":{"name":"Cliente"}}],
              "messages":[{
                "from":"5515999990000",
                "id":"wamid.123",
                "type":"text",
                "text":{"body":"oi"}
              }]
            }}]}]}
            """;

    @Test
    void mesmaMensagemSoEhProcessadaUmaVez() throws Exception {
        AtomicInteger botCalls = new AtomicInteger();
        AtomicInteger sends = new AtomicInteger();
        BotWebhookService service = service(new FakeDeduplicator(), botCalls,
                whatsApp((phoneNumberId, to, text) -> sends.incrementAndGet()), SECRET);

        service.process(BODY, sign(SECRET, BODY));
        service.process(BODY, sign(SECRET, BODY));

        assertEquals(1, botCalls.get());
        assertEquals(1, sends.get());
    }

    @Test
    void semAppSecretWebhookEhRejeitado() throws Exception {
        BotWebhookService service = service(new FakeDeduplicator(), new AtomicInteger(),
                whatsApp((phoneNumberId, to, text) -> { }), "");

        ApiException exception = assertThrows(ApiException.class,
                () -> service.process(BODY, sign(SECRET, BODY)));

        assertEquals(403, exception.status().value());
    }

    @Test
    void assinaturaInvalidaEhRejeitada() {
        BotWebhookService service = service(new FakeDeduplicator(), new AtomicInteger(),
                whatsApp((phoneNumberId, to, text) -> { }), SECRET);

        ApiException exception = assertThrows(ApiException.class,
                () -> service.process(BODY, "sha256=assinatura-invalida"));

        assertEquals(403, exception.status().value());
    }

    @Test
    void falhaNoEnvioLiberaMensagemParaRetry() throws Exception {
        FakeDeduplicator deduplicator = new FakeDeduplicator();
        AtomicInteger attempts = new AtomicInteger();
        BotWebhookService service = service(deduplicator, new AtomicInteger(),
                whatsApp((phoneNumberId, to, text) -> {
                    if (attempts.incrementAndGet() == 1) {
                        throw new IllegalStateException("Meta indisponível");
                    }
                }), SECRET);

        service.process(BODY, sign(SECRET, BODY));
        service.process(BODY, sign(SECRET, BODY));

        assertEquals(2, attempts.get());
    }

    private static BotWebhookService service(FakeDeduplicator deduplicator,
                                             AtomicInteger botCalls,
                                             WhatsAppClient whatsApp,
                                             String appSecret) {
        DataSource dataSource = (DataSource) Proxy.newProxyInstance(
                DataSource.class.getClassLoader(),
                new Class<?>[]{DataSource.class},
                (proxy, method, args) -> null);
        TenantLookup lookup = new TenantLookup(dataSource) {
            @Override
            public Optional<UUID> byWhatsappPhoneId(String phoneNumberId) {
                return Optional.of(UUID.fromString("11111111-1111-1111-1111-111111111111"));
            }
        };

        BotService bot = new BotService(null, null, null, null, null, null,
                null, null, null, null, null) {
            @Override
            public List<String> handle(String phone, String profileName, String body) {
                botCalls.incrementAndGet();
                return List.of("resposta");
            }
        };

        return new BotWebhookService(lookup, bot, whatsApp, deduplicator, "verify-token", appSecret);
    }

    private static WhatsAppClient whatsApp(TextSender sender) {
        return new WhatsAppClient() {
            @Override
            public void sendText(String phoneNumberId, String toE164, String text) {
                sender.send(phoneNumberId, toE164, text);
            }

            @Override
            public void sendTemplate(String phoneNumberId, String toE164, String templateName,
                                     String languageCode, List<String> parameters, boolean authentication) {
                throw new UnsupportedOperationException("Template não usado neste teste");
            }
        };
    }

    @FunctionalInterface
    private interface TextSender {
        void send(String phoneNumberId, String toE164, String text);
    }

    private static String sign(String secret, String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    }

    private static final class FakeDeduplicator implements WhatsAppMessageDeduplicator {
        private final Set<String> claimed = new HashSet<>();

        @Override
        public boolean claim(String messageId) {
            return claimed.add(messageId);
        }

        @Override
        public void release(String messageId) {
            claimed.remove(messageId);
        }
    }
}
