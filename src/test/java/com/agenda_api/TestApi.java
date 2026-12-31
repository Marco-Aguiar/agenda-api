package com.agenda_api;

import com.agenda_api.common.Json;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

/** A API inteira contra Postgres e Redis reais (Testcontainers), para testes que falam HTTP com ela. */
public class TestApi implements AutoCloseable {

    private static final String APP_PASSWORD = "app-test-password";

    private final PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:17-alpine");
    private final GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    private final HttpClient http = HttpClient.newHttpClient();
    public final ConfigurableApplicationContext app;
    private final String base;

    /** Sem a exigência de aceite (termos do dono e consentimento no link): os testes de cada área não dependem dela. */
    public TestApi() {
        this(false);
    }

    /** enforceLegal=true liga agenda.legal.enforce, como em produção. */
    public TestApi(boolean enforceLegal) {
        this(enforceLegal, new String[0]);
    }

    /** extraArgs: propriedades a mais (por exemplo, WhatsApp em modo real apontando para uma Meta falsa). */
    public TestApi(boolean enforceLegal, String... extraArgs) {
        pg.start();
        redis.start();
        app = AgendaApiApplication.application().run(java.util.stream.Stream.concat(java.util.stream.Stream.of(
                "--server.port=0",
                "--spring.main.banner-mode=off",
                "--spring.datasource.url=" + pg.getJdbcUrl(),
                "--spring.datasource.username=agenda_app",
                "--spring.datasource.password=" + APP_PASSWORD,
                "--spring.flyway.user=" + pg.getUsername(),
                "--spring.flyway.password=" + pg.getPassword(),
                "--spring.flyway.placeholders.apppassword=" + APP_PASSWORD,
                "--spring.data.redis.host=" + redis.getHost(),
                "--spring.data.redis.port=" + redis.getMappedPort(6379),
                "--agenda.jwt.secret=0123456789abcdef0123456789abcdef",
                "--agenda.legal.enforce=" + enforceLegal,
                "--agenda.jobs.initial-delay-ms=3600000"), java.util.Arrays.stream(extraArgs)).toArray(String[]::new));
        base = "http://localhost:" + app.getEnvironment().getProperty("local.server.port");
    }

    @Override
    public void close() {
        app.close();
        redis.stop();
        pg.stop();
    }

    public HttpResponse<String> send(String method, String path, String token, String json) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + path))
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
        if (json != null) request.header("Content-Type", "application/json");
        if (token != null) request.header("Authorization", "Bearer " + token);
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** Para testar cookie e CSRF: headers em pares nome, valor (Cookie, Origin, Authorization...). */
    public HttpResponse<String> sendWith(String method, String path, String json, String... headers) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + path))
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
        if (json != null) request.header("Content-Type", "application/json");
        if (headers.length > 0) request.headers(headers);
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** Exige o status esperado e devolve o corpo já convertido (Map, List...). */
    public Object json(int expectedStatus, String method, String path, String token, String json) throws Exception {
        HttpResponse<String> response = send(method, path, token, json);
        if (response.statusCode() != expectedStatus) {
            throw new AssertionError(method + " " + path + " devolveu " + response.statusCode()
                    + " (esperado " + expectedStatus + "): " + response.body());
        }
        return response.body().isEmpty() ? null : Json.parse(response.body());
    }

    /** WhatsApp e horário de funcionamento: o que falta para o link público depois de serviço e profissional. */
    public void enableWhatsAppAndHours(String tenantId) throws Exception {
        // Conexão simulada (o padrão dos testes é agenda.whatsapp.simulated=true): sem token, nada sai de verdade.
        sql("INSERT INTO whatsapp_connections(tenant_id, status, simulated, waba_id, phone_number_id) VALUES ('"
                + tenantId + "', 'CONNECTED', true, '1000000001', 'wa-" + tenantId + "')");
        sql("INSERT INTO business_hours(tenant_id, weekday, open_min, close_min) VALUES ('" + tenantId + "', 1, 480, 1200)");
    }

    /** Fonte da agenda: sem ela o profissional não entra no link público, no rodízio nem no bot. */
    public void internalAgenda(String token, String professionalId) throws Exception {
        json(200, "PUT", "/api/professionals/" + professionalId + "/agenda-source/internal", token, null);
    }

    /** Como dono do banco (sem RLS): só para montar cenário. Devolve a primeira coluna da primeira linha. */
    public String sql(String statement) throws Exception {
        try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword())) {
            return first(c, statement);
        }
    }

    /** Como a aplicação (sujeita ao RLS), com o tenant informado ("" = nenhum). */
    public String sqlAsApp(String tenantId, String statement) throws Exception {
        try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), "agenda_app", APP_PASSWORD)) {
            first(c, "SELECT set_config('app.tenant_id', '" + tenantId + "', false)");
            return first(c, statement);
        }
    }

    private static String first(Connection c, String statement) throws Exception {
        try (Statement st = c.createStatement()) {
            if (!st.execute(statement)) return null;
            try (ResultSet rs = st.getResultSet()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }
}
