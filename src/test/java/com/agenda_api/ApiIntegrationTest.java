package com.agenda_api;

import com.agenda_api.common.Json;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sobe a API inteira contra Postgres e Redis reais (Testcontainers) e fala HTTP com ela:
 * health/readiness, cabeçalhos, erros públicos e permissões por papel e por estabelecimento.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ApiIntegrationTest {

    static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:17-alpine");
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    static final HttpClient HTTP = HttpClient.newHttpClient();

    static ConfigurableApplicationContext app;
    static String base;
    static String ownerA, ownerB;
    static String professionalIdA;

    @BeforeAll
    static void start() throws Exception {
        PG.start();
        REDIS.start();
        app = AgendaApiApplication.application().run(
                "--server.port=0",
                "--spring.main.banner-mode=off",
                "--spring.datasource.url=" + PG.getJdbcUrl(),
                "--spring.datasource.username=agenda_app",
                "--spring.datasource.password=app-test-password",
                "--spring.flyway.user=" + PG.getUsername(),
                "--spring.flyway.password=" + PG.getPassword(),
                "--spring.flyway.placeholders.apppassword=app-test-password",
                "--spring.data.redis.host=" + REDIS.getHost(),
                "--spring.data.redis.port=" + REDIS.getMappedPort(6379),
                "--agenda.jwt.secret=0123456789abcdef0123456789abcdef",
                "--agenda.legal.enforce=false", // exigência de aceite coberta em LgpdIntegrationTest
                "--agenda.jobs.initial-delay-ms=3600000");
        base = "http://localhost:" + app.getEnvironment().getProperty("local.server.port");

        ownerA = signup("Barbearia A", "dono@a.test");
        ownerB = signup("Barbearia B", "dono@b.test");
        HttpResponse<String> created = send("POST", "/api/professionals", ownerA,
                "{\"displayName\":\"Prof A\",\"email\":\"prof@a.test\",\"password\":\"senha-segura-1\"}");
        assertThat(created.statusCode()).isEqualTo(201);
        professionalIdA = (String) Json.path(Json.parse(created.body()), "id");
    }

    @AfterAll
    static void stop() {
        if (app != null) app.close();
        REDIS.stop();
        PG.stop();
    }

    @Test
    @Order(1)
    void healthPublicoNaoExpoeDetalhes() throws Exception {
        for (String path : new String[]{"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"}) {
            HttpResponse<String> response = send("GET", path, null, null);
            assertThat(response.statusCode()).as(path).isEqualTo(200);
            assertThat(response.body()).as(path).contains("\"status\":\"UP\"")
                    .doesNotContain("components", "details", "PostgreSQL", "version");
        }
        assertThat(send("GET", "/actuator/env", null, null).statusCode()).isEqualTo(401);
        assertThat(send("GET", "/actuator/env", ownerA, null).statusCode()).isEqualTo(404);
    }

    @Test
    @Order(1)
    void todaRespostaTemRequestIdECabecalhosDeSeguranca() throws Exception {
        HttpResponse<String> generated = send("GET", "/api/auth/me", null, null);
        assertThat(generated.statusCode()).isEqualTo(401);
        assertThat(UUID.fromString(generated.headers().firstValue("X-Request-Id").orElseThrow())).isNotNull();
        assertThat(generated.headers().firstValue("X-Content-Type-Options")).contains("nosniff");
        assertThat(generated.headers().firstValue("X-Frame-Options")).contains("DENY");
        assertThat(generated.headers().firstValue("Referrer-Policy")).contains("no-referrer");
        assertThat(generated.headers().firstValue("Content-Security-Policy")).isPresent();

        HttpRequest withId = HttpRequest.newBuilder(URI.create(base + "/actuator/health"))
                .header("X-Request-Id", "pedido-do-proxy-42").build();
        assertThat(HTTP.send(withId, HttpResponse.BodyHandlers.ofString()).headers().firstValue("X-Request-Id"))
                .contains("pedido-do-proxy-42");

        HttpRequest forged = HttpRequest.newBuilder(URI.create(base + "/actuator/health"))
                .header("X-Request-Id", "x\"} {\"forjado\":1").build();
        assertThat(HTTP.send(forged, HttpResponse.BodyHandlers.ofString()).headers().firstValue("X-Request-Id")
                .orElseThrow()).doesNotContain("forjado");
    }

    @Test
    @Order(1)
    void corsSoLiberaAOrigemConfigurada() throws Exception {
        assertThat(preflight("http://localhost:5173").headers().firstValue("Access-Control-Allow-Origin"))
                .contains("http://localhost:5173");
        HttpResponse<String> other = preflight("https://outro-site.test");
        assertThat(other.statusCode()).isEqualTo(403);
        assertThat(other.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
    }

    @Test
    @Order(1)
    void errosDeEntradaSaemNoFormatoDaApiSemDetalheInterno() throws Exception {
        HttpResponse<String> tooLong = send("POST", "/api/auth/login", null,
                "{\"email\":\"" + "a".repeat(300) + "@a.test\",\"password\":\"x\"}");
        assertThat(tooLong.statusCode()).isEqualTo(400);
        assertThat(tooLong.body()).startsWith("{\"error\":\"Campo 'email' inválido");

        HttpResponse<String> broken = send("POST", "/api/auth/login", null, "{isto não é json");
        assertThat(broken.statusCode()).isEqualTo(400);
        assertThat(broken.body()).isEqualTo("{\"error\":\"Requisição inválida\"}");

        HttpResponse<String> missing = send("GET", "/api/nao-existe", ownerA, null);
        assertThat(missing.statusCode()).isEqualTo(404);
        assertThat(missing.body()).isEqualTo("{\"error\":\"Não encontrado\"}");

        // A validação de negócio que já existia continua respondendo com a mesma mensagem.
        HttpResponse<String> business = send("POST", "/api/auth/login", null, "{}");
        assertThat(business.statusCode()).isEqualTo(400);
        assertThat(business.body()).isEqualTo("{\"error\":\"Informe e-mail e senha\"}");
    }

    @Test
    @Order(1)
    void papeisSoFazemOQueLhesCabe() throws Exception {
        assertThat(send("POST", "/api/auth/managers", ownerA,
                "{\"name\":\"Gerente A\",\"email\":\"gerente@a.test\",\"password\":\"senha-segura-2\"}").statusCode())
                .isEqualTo(201);
        String professional = login("prof@a.test", "senha-segura-1");
        String manager = login("gerente@a.test", "senha-segura-2");

        for (String token : new String[]{professional, manager}) {
            assertThat(send("GET", "/api/tenant", token, null).statusCode()).isEqualTo(200);
            assertThat(send("PUT", "/api/tenant", token, "{\"name\":\"Tomado\"}").statusCode()).isEqualTo(403);
            assertThat(send("POST", "/api/auth/managers", token,
                    "{\"name\":\"X\",\"email\":\"x@a.test\",\"password\":\"senha-segura-3\"}").statusCode()).isEqualTo(403);
            assertThat(send("POST", "/api/professionals", token,
                    "{\"displayName\":\"Y\",\"email\":\"y@a.test\",\"password\":\"senha-segura-4\"}").statusCode()).isEqualTo(403);
        }
        assertThat(send("PUT", "/api/tenant", ownerA, "{\"name\":\"Barbearia A2\"}").statusCode()).isEqualTo(200);
        assertThat(send("GET", "/api/tenant", null, null).statusCode()).isEqualTo(401);
        assertThat(send("GET", "/api/tenant", "token.invalido.aqui", null).statusCode()).isEqualTo(401);
    }

    @Test
    @Order(1)
    void umEstabelecimentoNaoEnxergaNemAlteraOOutro() throws Exception {
        assertThat(send("GET", "/api/professionals/" + professionalIdA, ownerA, null).statusCode()).isEqualTo(200);

        assertThat(send("GET", "/api/professionals", ownerB, null).body()).doesNotContain(professionalIdA);
        assertThat(send("GET", "/api/professionals/" + professionalIdA, ownerB, null).statusCode()).isEqualTo(404);
        assertThat(send("PUT", "/api/professionals/" + professionalIdA, ownerB, "{\"displayName\":\"Invadido\"}")
                .statusCode()).isEqualTo(404);
        assertThat(send("GET", "/api/auth/managers", ownerB, null).body()).doesNotContain("gerente@a.test");
        assertThat(send("GET", "/api/professionals/" + professionalIdA, ownerA, null).body()).contains("Prof A");
    }

    /** Por último: derruba o Redis e a readiness tem de cair, com a liveness intacta. */
    @Test
    @Order(2)
    void readinessCaiQuandoORedisCai() throws Exception {
        REDIS.stop();

        HttpResponse<String> readiness = send("GET", "/actuator/health/readiness", null, null);
        assertThat(readiness.statusCode()).isEqualTo(503);
        assertThat(readiness.body()).contains("\"status\":\"DOWN\"").doesNotContain("Redis", "Exception");
        assertThat(send("GET", "/actuator/health/liveness", null, null).statusCode()).isEqualTo(200);
    }

    private static String signup(String business, String email) throws Exception {
        HttpResponse<String> response = send("POST", "/api/auth/signup", null,
                "{\"businessName\":\"" + business + "\",\"ownerName\":\"Dono\",\"email\":\"" + email
                        + "\",\"password\":\"senha-segura-0\"}");
        assertThat(response.statusCode()).isEqualTo(201);
        return (String) Json.path(Json.parse(response.body()), "token");
    }

    private static String login(String email, String password) throws Exception {
        HttpResponse<String> response = send("POST", "/api/auth/login", null,
                "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
        assertThat(response.statusCode()).isEqualTo(200);
        return (String) Json.path(Json.parse(response.body()), "token");
    }

    private static HttpResponse<String> preflight(String origin) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/api/auth/login"))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", origin).header("Access-Control-Request-Method", "POST").build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> send(String method, String path, String token, String json) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + path))
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
        if (json != null) request.header("Content-Type", "application/json");
        if (token != null) request.header("Authorization", "Bearer " + token);
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
