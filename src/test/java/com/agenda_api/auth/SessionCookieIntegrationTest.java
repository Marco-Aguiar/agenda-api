package com.agenda_api.auth;

import com.agenda_api.TestApi;
import com.agenda_api.appointment.CodeHasher;
import com.agenda_api.common.Json;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Sessão por cookie HttpOnly convivendo com o Bearer antigo, contra a API de verdade. */
class SessionCookieIntegrationTest {

    static final String ORIGIN = "http://localhost:5173"; // está no padrão de agenda.cors.allowed-origins
    static final String PHONE = "+5515999990001";
    static TestApi api;
    static String tenantA, slugA, tenantB, slugB, ownerToken, signupCookie, customerA;

    @BeforeAll
    static void start() throws Exception {
        api = new TestApi();
        HttpResponse<String> a = api.send("POST", "/api/auth/signup", null,
                "{\"businessName\":\"Barbearia A\",\"ownerName\":\"Dona A\",\"email\":\"dono@a.test\",\"password\":\"senha-segura-0\"}");
        assertThat(a.statusCode()).isEqualTo(201);
        signupCookie = setCookie(a);
        ownerToken = (String) Json.path(Json.parse(a.body()), "token");
        tenantA = (String) Json.path(Json.parse(a.body()), "tenantId");
        Object b = api.json(201, "POST", "/api/auth/signup", null,
                "{\"businessName\":\"Barbearia B\",\"ownerName\":\"Dono B\",\"email\":\"dono@b.test\",\"password\":\"senha-segura-0\"}");
        tenantB = (String) Json.path(b, "tenantId");
        slugA = api.sql("SELECT slug FROM tenants WHERE id = '" + tenantA + "'");
        slugB = api.sql("SELECT slug FROM tenants WHERE id = '" + tenantB + "'");
        customerA = api.sql("INSERT INTO customers(tenant_id, name, email, phone) VALUES ('" + tenantA
                + "', 'Cliente A', 'cli@a.test', '" + PHONE + "') RETURNING id");
        // Link liberado em A: pedir código de acesso exige o estabelecimento pronto.
        String service = (String) Json.path(api.json(201, "POST", "/api/catalog/services", ownerToken, "{\"name\":\"Corte\"}"), "id");
        String pro = (String) Json.path(api.json(201, "POST", "/api/professionals", ownerToken,
                "{\"displayName\":\"Ana\",\"email\":\"ana@a.test\",\"password\":\"senha-segura-1\"}"), "id");
        api.json(200, "PUT", "/api/professionals/" + pro + "/work-windows", ownerToken,
                "[{\"weekday\":1,\"startMin\":480,\"endMin\":1200}]");
        api.json(200, "PUT", "/api/professionals/" + pro + "/services", ownerToken,
                "[{\"serviceId\":\"" + service + "\",\"durationMin\":30,\"priceCents\":5000,\"active\":true}]");
        api.internalAgenda(ownerToken, pro);
        api.enableWhatsAppAndHours(tenantA);
    }

    @AfterAll
    static void stop() {
        if (api != null) api.close();
    }

    @Test
    void cadastroELoginGravamCookieHttpOnlyComOsAtributosCertos() throws Exception {
        HttpResponse<String> login = api.send("POST", "/api/auth/login", null,
                "{\"email\":\"dono@a.test\",\"password\":\"senha-segura-0\"}");

        assertThat(login.statusCode()).isEqualTo(200);
        for (String cookie : new String[]{signupCookie, setCookie(login)}) {
            assertThat(cookie).startsWith("agenda_session=ey")
                    .contains("; HttpOnly", "; SameSite=Lax", "; Path=/api", "; Max-Age=43200")
                    .doesNotContain("Secure"); // http local; em prod é obrigatório (ver abaixo e ProdConfigValidatorTest)
        }
    }

    @Test
    void emProducaoOCookieSaiComSecure() {
        assertThat(new SessionCookies(true).header("agenda_session", "x", Duration.ofHours(12)))
                .contains("; Secure", "; HttpOnly", "; SameSite=Lax", "; Path=/api");
    }

    @Test
    void soOCookieAutenticaEOBearerAntigoTambem() throws Exception {
        HttpResponse<String> viaCookie = api.sendWith("GET", "/api/auth/me", null, "Cookie", pair(signupCookie));
        HttpResponse<String> viaBearer = api.send("GET", "/api/auth/me", ownerToken, null);

        assertThat(viaCookie.statusCode()).isEqualTo(200);
        assertThat(viaCookie.body()).contains(tenantA).doesNotContain("token", ownerToken);
        assertThat(viaBearer.statusCode()).isEqualTo(200);
    }

    @Test
    void semSessaoMeDevolve401NoFormatoDeErro() throws Exception {
        HttpResponse<String> staff = api.send("GET", "/api/auth/me", null, null);
        HttpResponse<String> customer = api.send("GET", "/api/public/" + slugA + "/me", null, null);

        assertThat(staff.statusCode()).isEqualTo(401);
        assertThat(staff.body()).isEqualTo("{\"error\":\"Não autenticado\"}");
        assertThat(customer.statusCode()).isEqualTo(401);
        assertThat(customer.body()).isEqualTo("{\"error\":\"Não autenticado\"}");
    }

    @Test
    void logoutLimpaOCookieEASessaoNaoVolta() throws Exception {
        String token = staffToken(UUID.fromString(newManager("sai@a.test")), Role.MANAGER);
        String cookie = "agenda_session=" + token;
        assertThat(api.sendWith("GET", "/api/auth/me", null, "Cookie", cookie).statusCode()).isEqualTo(200);

        assertThat(api.sendWith("GET", "/api/auth/logout", null, "Cookie", cookie).statusCode()).isNotEqualTo(204);
        assertThat(api.sendWith("GET", "/api/auth/me", null, "Cookie", cookie).statusCode()).isEqualTo(200);

        HttpResponse<String> logout = api.sendWith("POST", "/api/auth/logout", null, "Cookie", cookie, "Origin", ORIGIN);

        assertThat(logout.statusCode()).isEqualTo(204);
        assertThat(setCookie(logout)).startsWith("agenda_session=;").contains("Max-Age=0", "HttpOnly", "Path=/api");
        // O token roubado antes do logout não serve mais, nem como cookie nem como Bearer.
        assertThat(api.sendWith("GET", "/api/auth/me", null, "Cookie", cookie).statusCode()).isEqualTo(401);
        assertThat(api.send("GET", "/api/auth/me", token, null).statusCode()).isEqualTo(401);
        // Sem sessão nenhuma, logout continua respondendo 204.
        assertThat(api.send("POST", "/api/auth/logout", null, null).statusCode()).isEqualTo(204);
    }

    @Test
    void csrfBloqueiaAlteracaoPorCookieVindaDeOutraOrigem() throws Exception {
        String cookie = pair(signupCookie);
        String body = "{\"tenantId\":\"" + tenantA + "\"}";
        String path = "/api/auth/switch-tenant";

        assertThat(api.sendWith("POST", path, body, "Cookie", cookie, "Origin", "https://site-estranho.test").statusCode())
                .isEqualTo(403);
        HttpResponse<String> referer = api.sendWith("POST", path, body, "Cookie", cookie,
                "Referer", "https://site-estranho.test/pagina");
        assertThat(referer.statusCode()).isEqualTo(403);
        assertThat(referer.body()).isEqualTo("{\"error\":\"Origem não permitida\"}");
        assertThat(api.sendWith("POST", path, body, "Cookie", cookie).statusCode()).isEqualTo(403);

        HttpResponse<String> ok = api.sendWith("POST", path, body, "Cookie", cookie, "Origin", ORIGIN);
        assertThat(ok.statusCode()).isEqualTo(200);
        assertThat(setCookie(ok)).startsWith("agenda_session=ey").contains("HttpOnly");
        assertThat(api.sendWith("POST", path, body, "Cookie", cookie, "Referer", ORIGIN + "/painel").statusCode())
                .isEqualTo(200);
        // Bearer puro não passa pela checagem de origem.
        assertThat(api.send("POST", path, ownerToken, body).statusCode()).isEqualTo(200);
    }

    @Test
    void trocaDeEstabelecimentoNaoAbreSessaoEmOutroTenant() throws Exception {
        HttpResponse<String> other = api.sendWith("POST", "/api/auth/switch-tenant", "{\"tenantId\":\"" + tenantB + "\"}",
                "Cookie", pair(signupCookie), "Origin", ORIGIN);

        assertThat(other.statusCode()).isEqualTo(403);
        assertThat(other.headers().firstValue("Set-Cookie")).isEmpty();
    }

    @Test
    void usuarioDesativadoPerdeOAcessoPeloCookie() throws Exception {
        String managerId = newManager("gerente@a.test");
        String cookie = "agenda_session=" + staffToken(UUID.fromString(managerId), Role.MANAGER);
        assertThat(api.sendWith("GET", "/api/auth/me", null, "Cookie", cookie).statusCode()).isEqualTo(200);

        api.json(200, "PATCH", "/api/auth/managers/" + managerId + "/active", ownerToken, "{\"active\":false}");

        HttpResponse<String> after = api.sendWith("GET", "/api/auth/me", null, "Cookie", cookie);
        assertThat(after.statusCode()).isEqualTo(401);
        assertThat(after.body()).isEqualTo("{\"error\":\"Acesso revogado\"}");
    }

    @Test
    void clienteGanhaCookieDoEstabelecimentoEEleNaoValeEmOutro() throws Exception {
        api.json(200, "POST", "/api/public/" + slugA + "/me/code", null, "{\"phone\":\"" + PHONE + "\"}");
        api.sql("UPDATE verification_codes SET code_hash = '" + CodeHasher.hash("123456", PHONE) + "' WHERE phone = '" + PHONE + "'");
        HttpResponse<String> token = api.send("POST", "/api/public/" + slugA + "/me/token", null,
                "{\"phone\":\"" + PHONE + "\",\"code\":\"123456\"}");
        assertThat(token.statusCode()).isEqualTo(200);
        String set = setCookie(token);
        assertThat(set).startsWith("agenda_customer_" + slugA + "=ey")
                .contains("; HttpOnly", "; SameSite=Lax", "; Path=/api", "; Max-Age=7200");
        String cookie = pair(set);
        String jwt = cookie.substring(cookie.indexOf('=') + 1);

        HttpResponse<String> me = api.sendWith("GET", "/api/public/" + slugA + "/me", null, "Cookie", cookie);
        assertThat(me.statusCode()).isEqualTo(200);
        assertThat(me.body()).contains(customerA, "Cliente A").doesNotContain(jwt);
        assertThat(api.sendWith("GET", "/api/public/" + slugA + "/me/appointments", null, "Cookie", cookie).statusCode())
                .isEqualTo(200);

        // No outro estabelecimento o cookie de A nem é lido; renomeado para B, o token é recusado.
        assertThat(api.sendWith("GET", "/api/public/" + slugB + "/me", null, "Cookie", cookie).statusCode()).isEqualTo(401);
        assertThat(api.sendWith("GET", "/api/public/" + slugB + "/me", null,
                "Cookie", "agenda_customer_" + slugB + "=" + jwt).statusCode()).isEqualTo(403);
        // Cookie de cliente não vale no painel, e cookie da equipe não identifica cliente.
        assertThat(api.sendWith("GET", "/api/customers", null, "Cookie", cookie).statusCode()).isEqualTo(401);
        assertThat(api.sendWith("GET", "/api/customers", null, "Cookie", "agenda_session=" + jwt).statusCode()).isEqualTo(403);
        assertThat(api.sendWith("GET", "/api/public/" + slugA + "/me", null, "Cookie", pair(signupCookie)).statusCode())
                .isEqualTo(401);

        // Logout do cliente: exige origem nossa, limpa o cookie e a sessão não volta.
        String logout = "/api/public/" + slugA + "/me/logout";
        assertThat(api.sendWith("POST", logout, null, "Cookie", cookie, "Referer", "https://site-estranho.test/").statusCode())
                .isEqualTo(403);
        HttpResponse<String> out = api.sendWith("POST", logout, null, "Cookie", cookie, "Origin", ORIGIN);
        assertThat(out.statusCode()).isEqualTo(204);
        assertThat(setCookie(out)).startsWith("agenda_customer_" + slugA + "=;").contains("Max-Age=0");
        assertThat(api.sendWith("GET", "/api/public/" + slugA + "/me", null, "Cookie", cookie).statusCode()).isEqualTo(401);
    }

    private static String newManager(String email) throws Exception {
        Object manager = api.json(201, "POST", "/api/auth/managers", ownerToken,
                "{\"name\":\"Gerente\",\"email\":\"" + email + "\",\"password\":\"senha-segura-0\"}");
        return (String) Json.path(manager, "userId");
    }

    private static String staffToken(UUID userId, Role role) {
        return api.app.getBean(JwtService.class)
                .issue(new AuthPrincipal(userId, UUID.fromString(tenantA), role), Duration.ofHours(1));
    }

    private static String setCookie(HttpResponse<String> response) {
        return response.headers().firstValue("Set-Cookie").orElseThrow();
    }

    /** "nome=valor" de um Set-Cookie, para mandar de volta no cabeçalho Cookie. */
    private static String pair(String setCookie) {
        return setCookie.substring(0, setCookie.indexOf(';'));
    }
}
