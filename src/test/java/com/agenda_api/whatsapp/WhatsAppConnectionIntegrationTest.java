package com.agenda_api.whatsapp;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.agenda_api.TestApi;
import com.agenda_api.common.Json;
import com.agenda_api.common.tenant.TenantRunner;
import com.agenda_api.notification.WhatsAppClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.InetSocketAddress;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Conexão do WhatsApp por estabelecimento em modo real, contra uma Graph API falsa (nenhuma chamada sai
 * para a Meta): Embedded Signup, token cifrado e nunca exposto, envio e webhook por estabelecimento,
 * templates idempotentes.
 */
class WhatsAppConnectionIntegrationTest {

    record Shop(String token, String tenant) {}

    /** Uma chamada recebida pela Graph API falsa. */
    record Call(String method, String path, String query, String authorization, String body) {}

    static final String APP_SECRET = "segredo-do-app-meta-de-teste-000001";
    static final String VERSION = "v21.0";
    static final AtomicInteger SEQ = new AtomicInteger();

    static HttpServer meta;
    static TestApi api;
    static final List<Call> calls = new CopyOnWriteArrayList<>();
    /** Resposta forçada por trecho do caminho: "status|corpo". */
    static final Map<String, String> forced = new ConcurrentHashMap<>();
    /** Templates que a Meta falsa já tem, por WABA. */
    static final Map<String, List<String>> remoteTemplates = new ConcurrentHashMap<>();
    static ListAppender<ILoggingEvent> logs;

    @BeforeAll
    static void start() throws Exception {
        meta = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        meta.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getQuery();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            calls.add(new Call(exchange.getRequestMethod(), path, query, exchange.getRequestHeaders().getFirst("Authorization"), body));
            String[] answer = answer(exchange.getRequestMethod(), path, query, body).split("\\|", 2);
            byte[] bytes = answer[1].getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(Integer.parseInt(answer[0]), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        meta.start();
        api = new TestApi(false,
                "--agenda.whatsapp.simulated=false",
                "--agenda.whatsapp.app-id=102938475610",
                "--agenda.whatsapp.app-secret=" + APP_SECRET,
                "--agenda.whatsapp.config-id=564738291056",
                "--agenda.whatsapp.token-encryption-key=chave-de-teste-com-mais-de-32-caracteres-0001",
                "--agenda.whatsapp.graph-url=http://localhost:" + meta.getAddress().getPort());
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME)).addAppender(logs);
    }

    @AfterAll
    static void stop() {
        if (api != null) api.close();
        if (meta != null) meta.stop(0);
    }

    @BeforeEach
    void reset() {
        calls.clear();
        forced.clear();
    }

    /** Graph API falsa: o token de cada conexão é "token-" + código, e o número sempre pertence à WABA. */
    static String answer(String method, String path, String query, String body) {
        for (Map.Entry<String, String> f : forced.entrySet()) {
            if (path.contains(f.getKey())) return f.getValue();
        }
        if (path.endsWith("/oauth/access_token")) {
            String code = query.replaceAll(".*code=([^&]+).*", "$1");
            return code.startsWith("invalido") ? "400|{\"error\":{\"message\":\"This authorization code has expired.\",\"code\":100}}"
                    : "200|{\"access_token\":\"token-" + code + "\",\"token_type\":\"bearer\"}";
        }
        if (path.endsWith("/debug_token")) {
            return "200|{\"data\":{\"is_valid\":true,\"scopes\":[\"whatsapp_business_management\",\"whatsapp_business_messaging\"]}}";
        }
        if (path.endsWith("/phone_numbers")) {
            String waba = path.split("/")[2];
            return "200|{\"data\":[{\"id\":\"" + waba.replace("10", "20") + "\",\"display_phone_number\":\"+55 11 4000-" + waba.substring(waba.length() - 4) + "\"}]}";
        }
        if (path.endsWith("/message_templates")) {
            String waba = path.split("/")[2];
            List<String> existing = remoteTemplates.computeIfAbsent(waba, w -> new CopyOnWriteArrayList<>());
            if (method.equals("GET")) {
                return "200|{\"data\":[" + existing.stream().map(n -> "{\"id\":\"tpl-" + n + "\",\"name\":\"" + n
                        + "\",\"language\":\"pt_BR\",\"status\":\"APPROVED\"}").collect(Collectors.joining(",")) + "]}";
            }
            String name = (String) Json.path(Json.parse(body), "name");
            existing.add(name);
            return "200|{\"id\":\"tpl-" + name + "\",\"status\":\"PENDING\",\"category\":\"UTILITY\"}";
        }
        return "200|{\"success\":true}"; // subscribed_apps, register e messages
    }

    @Test
    void conectaPeloEmbeddedSignupGuardaTokenCifradoEProvisionaTemplatesSemRepetir() throws Exception {
        Shop s = signup();
        Object before = api.json(200, "GET", "/api/integrations/whatsapp", s.token(), null);
        assertThat(Json.path(before, "status")).isEqualTo("NOT_CONNECTED");
        assertThat(Json.path(before, "mode")).isEqualTo("REAL");
        assertThat(Json.path(before, "signup", "appId")).isEqualTo("102938475610");
        assertThat(Json.path(before, "signup", "configId")).isEqualTo("564738291056");
        assertThat(missing(s)).contains("WHATSAPP");

        String waba = waba(), phone = phoneOf(waba), secret = "token-codigoA" + SEQ.get();
        HttpResponse<String> connected = connect(s, "codigoA" + SEQ.get(), waba, phone, "\"businessId\":\"3000000001\",");
        assertThat(connected.statusCode()).as(connected.body()).isEqualTo(200);
        Object view = Json.parse(connected.body());
        assertThat(Json.path(view, "status")).isEqualTo("CONNECTED");
        assertThat(Json.path(view, "active")).isEqualTo(true);
        assertThat(Json.path(view, "simulated")).isEqualTo(false);
        assertThat(Json.path(view, "wabaId")).isEqualTo(waba);
        assertThat(Json.path(view, "phoneNumberId")).isEqualTo(phone);
        assertThat(Json.path(view, "businessId")).isEqualTo("3000000001");
        assertThat((String) Json.path(view, "displayPhoneNumber")).startsWith("+55 11 4000-");
        assertThat(String.valueOf(Json.path(view, "scopes"))).contains("whatsapp_business_messaging");
        assertThat(Json.path(view, "connectedAt")).isNotNull();
        assertThat(missing(s)).doesNotContain("WHATSAPP");

        // Fluxo oficial: troca do código com as credenciais do app, assinatura do webhook e registro com o token do cliente.
        Call exchange = only("/oauth/access_token");
        assertThat(exchange.query()).contains("client_id=102938475610", "client_secret=" + APP_SECRET, "code=codigoA");
        assertThat(only("/" + waba + "/subscribed_apps").authorization()).isEqualTo("Bearer " + secret);
        Call register = only("/" + phone + "/register");
        assertThat(register.authorization()).isEqualTo("Bearer " + secret);
        assertThat((String) Json.path(Json.parse(register.body()), "pin")).matches("\\d{6}");

        // Em repouso só existe o texto cifrado, e nenhuma resposta ou log leva o token.
        String stored = api.sql("SELECT access_token_enc || ' ' || registration_pin_enc FROM whatsapp_connections WHERE tenant_id = '" + s.tenant() + "'");
        assertThat(stored).isNotBlank().doesNotContain(secret, "token-");
        assertThat(connected.body()).doesNotContain(secret, "token-", APP_SECRET);
        assertThat(api.send("GET", "/api/integrations/whatsapp", s.token(), null).body()).doesNotContain(secret, "token-", APP_SECRET);
        assertThat(api.send("GET", "/api/tenant", s.token(), null).body()).doesNotContain(secret);

        // Templates: os 10 foram criados na WABA do estabelecimento logo após conectar.
        List<?> templates = (List<?>) api.json(200, "GET", "/api/integrations/whatsapp/templates", s.token(), null);
        assertThat(templates).hasSize(10).allMatch(t -> "PENDING".equals(Json.path(t, "status")));
        assertThat(created(waba)).hasSize(10).allMatch(c -> c.authorization().equals("Bearer " + secret));
        Call auth = created(waba).stream().filter(c -> c.body().contains("codigo_verificacao")).findFirst().orElseThrow();
        assertThat(Json.path(Json.parse(auth.body()), "category")).isEqualTo("AUTHENTICATION");
        assertThat(Json.path(Json.parse(auth.body()), "components", 2, "buttons", 0, "otp_type")).isEqualTo("COPY_CODE");
        Call utility = created(waba).stream().filter(c -> c.body().contains("lembrete_agendamento")).findFirst().orElseThrow();
        assertThat((String) Json.path(Json.parse(utility.body()), "components", 0, "text")).contains("{{1}}", "{{4}}");
        assertThat((List<?>) Json.path(Json.parse(utility.body()), "components", 0, "example", "body_text", 0)).hasSize(4);

        // Sincronizar e reconectar de novo não cria template repetido nem registra o número outra vez.
        calls.clear();
        List<?> synced = (List<?>) api.json(200, "POST", "/api/integrations/whatsapp/templates/sync", s.token(), null);
        assertThat(synced).hasSize(10).allMatch(t -> "APPROVED".equals(Json.path(t, "status")));
        assertThat(Json.path(api.json(200, "POST", "/api/integrations/whatsapp/reconnect", s.token(), null), "status")).isEqualTo("CONNECTED");
        assertThat(created(waba)).isEmpty();
        assertThat(callsTo("/register")).isEmpty();
        assertThat(callsTo("/oauth/access_token")).isEmpty();
        assertThat(callsTo("/subscribed_apps")).hasSize(1); // reassinar é idempotente na Meta
        assertThat(api.sql("SELECT count(*) FROM whatsapp_templates WHERE tenant_id = '" + s.tenant() + "'")).isEqualTo("10");

        assertThat(String.join("\n", loggedMessages())).doesNotContain(secret, APP_SECRET);
    }

    @Test
    void erroDaMetaFicaRegistradoSemSegredoEReconectarRepeteSoOQueFaltou() throws Exception {
        Shop s = signup();
        String waba = waba(), phone = phoneOf(waba);

        HttpResponse<String> expired = connect(s, "invalido1", waba, phone, "");
        assertThat(expired.statusCode()).isEqualTo(502);
        assertThat(expired.body()).contains("authorization code has expired").doesNotContain(APP_SECRET, "invalido1");
        assertThat(Json.path(api.json(200, "GET", "/api/integrations/whatsapp", s.token(), null), "status")).isEqualTo("NOT_CONNECTED");

        // A Meta devolve um erro citando o token: ele não pode chegar à resposta, ao banco nem ao log.
        String code = "codigoErro" + SEQ.incrementAndGet(), secret = "token-" + code;
        String leaked = "EAAGm0PX4ZCpsBAKq7mXw2LpR9tKz4NAbCdEfGh1234567890";
        forced.put("/register", "400|{\"error\":{\"message\":\"Two-step PIN mismatch for token " + leaked + "\",\"code\":133005}}");
        HttpResponse<String> failed = connect(s, code, waba, phone, "");
        assertThat(failed.statusCode()).isEqualTo(502);
        assertThat(failed.body()).contains("133005").doesNotContain(leaked, secret);
        Object error = api.json(200, "GET", "/api/integrations/whatsapp", s.token(), null);
        assertThat(Json.path(error, "status")).isEqualTo("ERROR");
        assertThat(Json.path(error, "active")).isEqualTo(false);
        assertThat((String) Json.path(error, "lastError")).contains("PIN mismatch").doesNotContain(leaked, secret);
        assertThat(missing(s)).contains("WHATSAPP");
        assertThat(api.send("POST", "/api/integrations/whatsapp/templates/sync", s.token(), null).statusCode()).isEqualTo(409);

        // Reconectar com o PIN certo: usa o token guardado (sem novo código) e conclui.
        forced.clear();
        calls.clear();
        Object ok = api.json(200, "POST", "/api/integrations/whatsapp/reconnect", s.token(), "{\"pin\":\"654321\"}");
        assertThat(Json.path(ok, "status")).isEqualTo("CONNECTED");
        assertThat(Json.path(ok, "lastError")).isNull();
        assertThat(callsTo("/oauth/access_token")).isEmpty();
        assertThat(Json.path(Json.parse(only("/" + phone + "/register").body()), "pin")).isEqualTo("654321");
        assertThat(only("/" + phone + "/register").authorization()).isEqualTo("Bearer " + secret);
        assertThat(String.join("\n", loggedMessages())).doesNotContain(leaked, secret);

        for (String bad : new String[]{"{\"code\":\"c\",\"wabaId\":\"../oauth\",\"phoneNumberId\":\"" + phone + "\"}",
                "{\"code\":\"c\",\"wabaId\":\"" + waba + "\"}", "{\"wabaId\":\"" + waba + "\",\"phoneNumberId\":\"" + phone + "\"}",
                "{\"code\":\"c\",\"wabaId\":\"" + waba + "\",\"phoneNumberId\":\"" + phone + "\",\"pin\":\"12\"}"}) {
            assertThat(api.send("POST", "/api/integrations/whatsapp/connect", s.token(), bad).statusCode()).as(bad).isEqualTo(400);
        }
    }

    @Test
    void cadaEstabelecimentoEnviaERecebeSoPeloProprioNumeroEToken() throws Exception {
        Shop a = signup(), b = signup();
        String wabaA = waba(), phoneA = phoneOf(wabaA), wabaB = waba(), phoneB = phoneOf(wabaB);
        assertThat(connect(a, "lojaA", wabaA, phoneA, "").statusCode()).isEqualTo(200);

        // B não vê nem toma a conexão de A.
        assertThat(Json.path(api.json(200, "GET", "/api/integrations/whatsapp", b.token(), null), "status")).isEqualTo("NOT_CONNECTED");
        assertThat(api.json(200, "GET", "/api/integrations/whatsapp/templates", b.token(), null)).isEqualTo(List.of());
        HttpResponse<String> stolen = connect(b, "lojaBroubando", wabaA, phoneA, "");
        assertThat(stolen.statusCode()).isEqualTo(409);
        assertThat(stolen.body()).contains("outro estabelecimento");
        assertThat(api.sqlAsApp(b.tenant(), "SELECT count(*) FROM whatsapp_connections")).isEqualTo("0");
        assertThat(api.sqlAsApp("", "SELECT count(*) FROM whatsapp_connections")).isEqualTo("0");
        assertThat(connect(b, "lojaB", wabaB, phoneB, "").statusCode()).isEqualTo(200);

        // Envio de notificação: cada um com o próprio token e número.
        calls.clear();
        WhatsAppClient client = api.app.getBean(WhatsAppClient.class);
        TenantRunner as = api.app.getBean(TenantRunner.class);
        as.runAs(UUID.fromString(a.tenant()), () -> client.sendTemplate("+5511999990001", "lembrete_agendamento", "pt_BR", List.of("x"), false));
        as.runAs(UUID.fromString(b.tenant()), () -> client.sendText("+5511999990002", "oi"));
        assertThat(only("/" + phoneA + "/messages").authorization()).isEqualTo("Bearer token-lojaA");
        assertThat(only("/" + phoneB + "/messages").authorization()).isEqualTo("Bearer token-lojaB");

        // Webhook: o phone_number_id acha o estabelecimento, e a resposta do bot sai pelo número dele.
        calls.clear();
        webhook(phoneB, "5511988880001", 200);
        Call reply = only("/" + phoneB + "/messages");
        assertThat(reply.authorization()).isEqualTo("Bearer token-lojaB");
        assertThat(reply.body()).contains("5511988880001");
        assertThat(callsTo("/" + phoneA + "/messages")).isEmpty();
        webhook(phoneB, "5511988880002", 403, "sha256=" + "0".repeat(64));

        // Desconectar: token apagado, link fecha, nada mais sai nem entra por esse número. B segue intacto.
        Object off = api.json(200, "DELETE", "/api/integrations/whatsapp", a.token(), null);
        assertThat(Json.path(off, "status")).isEqualTo("DISCONNECTED");
        assertThat(Json.path(off, "disconnectedAt")).isNotNull();
        assertThat(api.sql("SELECT (access_token_enc IS NULL AND registration_pin_enc IS NULL)::text FROM whatsapp_connections WHERE tenant_id = '" + a.tenant() + "'")).isEqualTo("true");
        assertThat(missing(a)).contains("WHATSAPP");
        calls.clear();
        webhook(phoneA, "5511988880003", 200);
        assertThat(calls).isEmpty();
        assertThatThrownBy(() -> as.runAs(UUID.fromString(a.tenant()), () -> client.sendText("+5511999990001", "oi")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("não está conectado");
        assertThat(calls).isEmpty();
        assertThat(api.send("POST", "/api/integrations/whatsapp/reconnect", a.token(), null).statusCode()).isEqualTo(409);
        assertThat(missing(b)).doesNotContain("WHATSAPP");

        // A reconecta com um novo código: o número já estava registrado, então não registra de novo.
        calls.clear();
        assertThat(api.send("POST", "/api/integrations/whatsapp/reconnect", a.token(), "{\"code\":\"lojaA2\",\"wabaId\":\"" + wabaA
                + "\",\"phoneNumberId\":\"" + phoneA + "\"}").statusCode()).isEqualTo(200);
        assertThat(callsTo("/register")).isEmpty();
        assertThat(missing(a)).doesNotContain("WHATSAPP");

        // Token recusado pela Meta no envio: a conexão deixa de valer até reconectar.
        forced.put("/" + phoneB + "/messages", "401|{\"error\":{\"message\":\"Error validating access token\",\"code\":190}}");
        assertThatThrownBy(() -> as.runAs(UUID.fromString(b.tenant()), () -> client.sendText("+5511999990002", "oi")))
                .isInstanceOf(IllegalStateException.class).hasMessageNotContaining("token-lojaB");
        assertThat(Json.path(api.json(200, "GET", "/api/integrations/whatsapp", b.token(), null), "status")).isEqualTo("ERROR");
        assertThat(missing(b)).contains("WHATSAPP");
    }

    @Test
    void soODonoConectaENinguemSemLoginConsulta() throws Exception {
        Shop s = signup();
        assertThat(api.send("GET", "/api/integrations/whatsapp", null, null).statusCode()).isEqualTo(401);
        assertThat(api.send("POST", "/api/integrations/whatsapp/connect", null, "{}").statusCode()).isEqualTo(401);
        Object manager = api.json(201, "POST", "/api/auth/managers", s.token(),
                "{\"name\":\"Gerente\",\"email\":\"gerente" + SEQ.incrementAndGet() + "@wa.test\",\"password\":\"senha-segura-2\"}");
        String managerToken = api.app.getBean(com.agenda_api.auth.JwtService.class).issue(new com.agenda_api.auth.AuthPrincipal(
                UUID.fromString((String) Json.path(manager, "userId")), UUID.fromString(s.tenant()), com.agenda_api.auth.Role.MANAGER),
                java.time.Duration.ofHours(1));
        api.json(200, "GET", "/api/integrations/whatsapp", managerToken, null);
        String waba = waba();
        assertThat(connect(new Shop(managerToken, s.tenant()), "gerente", waba, phoneOf(waba), "").statusCode()).isEqualTo(403);
        assertThat(api.send("DELETE", "/api/integrations/whatsapp", managerToken, null).statusCode()).isEqualTo(403);
        assertThat(api.send("POST", "/api/integrations/whatsapp/templates/sync", managerToken, null).statusCode()).isEqualTo(403);
        assertThat(calls).isEmpty();
    }

    // ------------------------------------------------------------------ apoio

    private static Shop signup() throws Exception {
        int n = SEQ.incrementAndGet();
        api.app.getBean(StringRedisTemplate.class).execute((RedisCallback<Object>) c -> {
            c.serverCommands().flushDb();
            return null;
        });
        Object a = api.json(201, "POST", "/api/auth/signup", null, "{\"businessName\":\"Loja " + n + "\",\"slug\":\"wa-" + n
                + "\",\"ownerName\":\"Dono\",\"email\":\"dono" + n + "@wa.test\",\"password\":\"senha-segura-0\"}");
        return new Shop((String) Json.path(a, "token"), (String) Json.path(a, "tenantId"));
    }

    /** WABA "10..." e o número dela "20..." (a Meta falsa devolve esse par). */
    private static String waba() {
        return "10" + String.format("%010d", SEQ.incrementAndGet());
    }

    private static String phoneOf(String waba) {
        return waba.replace("10", "20");
    }

    private static HttpResponse<String> connect(Shop s, String code, String waba, String phone, String extra) throws Exception {
        return api.send("POST", "/api/integrations/whatsapp/connect", s.token(), "{" + extra + "\"code\":\"" + code
                + "\",\"wabaId\":\"" + waba + "\",\"phoneNumberId\":\"" + phone + "\"}");
    }

    private static void webhook(String phoneNumberId, String from, int expected, String... signature) throws Exception {
        String body = "{\"entry\":[{\"changes\":[{\"value\":{\"metadata\":{\"phone_number_id\":\"" + phoneNumberId
                + "\"},\"contacts\":[{\"profile\":{\"name\":\"Cliente\"}}],\"messages\":[{\"from\":\"" + from
                + "\",\"id\":\"wamid." + SEQ.incrementAndGet() + "\",\"type\":\"text\",\"text\":{\"body\":\"oi\"}}]}}]}]}";
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(APP_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String valid = "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        assertThat(api.sendWith("POST", "/api/bot/whatsapp", body, "X-Hub-Signature-256",
                signature.length == 0 ? valid : signature[0]).statusCode()).isEqualTo(expected);
    }

    @SuppressWarnings("unchecked")
    private static List<String> missing(Shop s) throws Exception {
        return (List<String>) Json.path(api.json(200, "GET", "/api/tenant/readiness", s.token(), null), "missing");
    }

    private static List<Call> callsTo(String pathPart) {
        return calls.stream().filter(c -> c.path().contains(pathPart)).toList();
    }

    private static Call only(String pathPart) {
        List<Call> found = callsTo(pathPart);
        assertThat(found).as(pathPart).hasSize(1);
        return found.get(0);
    }

    private static List<Call> created(String waba) {
        return calls.stream().filter(c -> c.method().equals("POST") && c.path().endsWith("/" + waba + "/message_templates")).toList();
    }

    private static List<String> loggedMessages() {
        List<String> out = new ArrayList<>();
        for (ILoggingEvent e : new ArrayList<>(logs.list)) {
            out.add(e.getFormattedMessage());
            if (e.getThrowableProxy() != null) out.add(String.valueOf(e.getThrowableProxy().getMessage()));
        }
        return out;
    }
}
