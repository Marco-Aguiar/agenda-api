package com.agenda_api.reactivation;

import com.agenda_api.TestApi;
import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.JwtService;
import com.agenda_api.auth.Role;
import com.agenda_api.common.Json;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Clientes sumidos e controle de reativação, por HTTP, contra banco real. Cada teste cria os próprios clientes. */
class ReactivationIntegrationTest {

    record Staff(String id, String token) {}

    static final AtomicInteger SEQ = new AtomicInteger();
    static TestApi api;
    static String owner, tenant, cut, beard;
    static String ownerB, tenantB;
    static Staff ana, bia;

    @BeforeAll
    static void start() throws Exception {
        api = new TestApi();
        Object a = api.json(201, "POST", "/api/auth/signup", null,
                "{\"businessName\":\"Barbearia A\",\"ownerName\":\"Dona A\",\"email\":\"dono@a.test\",\"password\":\"senha-segura-0\"}");
        owner = (String) Json.path(a, "token");
        tenant = (String) Json.path(a, "tenantId");
        Object b = api.json(201, "POST", "/api/auth/signup", null,
                "{\"businessName\":\"Barbearia B\",\"ownerName\":\"Dono B\",\"email\":\"dono@b.test\",\"password\":\"senha-segura-0\"}");
        ownerB = (String) Json.path(b, "token");
        tenantB = (String) Json.path(b, "tenantId");
        cut = service("Corte");
        beard = service("Barba");
        ana = professional("Ana");
        bia = professional("Bia");
    }

    @AfterAll
    static void stop() {
        if (api != null) api.close();
    }

    @Test
    void listaQuemNaoVemHaMaisDeXDiasComOsNumerosDoCliente() throws Exception {
        String sixty = customer(tenant, 200), ten = customer(tenant, 200), hundred = customer(tenant, 200);
        paidVisit(sixty, ana, cut, 90, 4000);
        paidVisit(sixty, ana, cut, 75, 4000);
        paidVisit(sixty, ana, beard, 60, 1000);
        paidVisit(ten, ana, cut, 10, 4000);
        paidVisit(hundred, ana, beard, 100, 3000);
        visit(hundred, ana, cut, 120, "NO_SHOW");     // falta não é visita
        visit(hundred, ana, cut, 5, "CANCELLED");     // cancelado recente não é visita

        List<?> byDefault = inactive(owner, "");
        assertThat(ids(byDefault)).contains(sixty, hundred).doesNotContain(ten);
        // Padrão: quem está há mais tempo sem vir primeiro.
        assertThat(ids(byDefault).indexOf(hundred)).isLessThan(ids(byDefault).indexOf(sixty));

        Object item = find(byDefault, sixty);
        assertThat(Json.path(item, "neverVisited")).isEqualTo(false);
        assertThat(Json.path(item, "daysSinceLastVisit")).isEqualTo(60L);
        assertThat(Json.path(item, "lastVisitAt")).isNotNull();
        assertThat(Json.path(item, "completedVisits")).isEqualTo(3L);
        assertThat(Json.path(item, "totalSpentCents")).isEqualTo(9000L);
        assertThat(Json.path(item, "topService", "serviceName")).isEqualTo("Corte");
        assertThat((String) Json.path(item, "phone")).startsWith("+55119");
        assertThat(Json.path(item, "name")).isNotNull();
        assertThat(Json.path(item, "lastContactedAt")).isNull();

        assertThat(ids(inactive(owner, "?days=90"))).contains(hundred).doesNotContain(sixty, ten);
        assertThat(ids(inactive(owner, "?days=5"))).contains(hundred, sixty, ten);

        List<String> bySpent = ids(inactive(owner, "?sort=spent"));
        assertThat(bySpent.indexOf(sixty)).isLessThan(bySpent.indexOf(hundred));
    }

    @Test
    void quemNuncaVeioSoApareceSePedidoEVemMarcado() throws Exception {
        String oldLead = customer(tenant, 80);
        String freshLead = customer(tenant, 2);
        String oldNoShow = customer(tenant, 80);
        visit(oldNoShow, ana, cut, 70, "NO_SHOW");

        assertThat(ids(inactive(owner, ""))).doesNotContain(oldLead, freshLead, oldNoShow);

        List<?> withNever = inactive(owner, "?includeNeverVisited=true");
        assertThat(ids(withNever)).contains(oldLead, oldNoShow).doesNotContain(freshLead);
        Object item = find(withNever, oldLead);
        assertThat(Json.path(item, "neverVisited")).isEqualTo(true);
        assertThat(Json.path(item, "lastVisitAt")).isNull();
        assertThat(Json.path(item, "daysSinceLastVisit")).isNull();
        assertThat(Json.path(item, "customerSince")).isNotNull();
        assertThat(Json.path(item, "completedVisits")).isEqualTo(0L);
        assertThat(Json.path(item, "totalSpentCents")).isEqualTo(0L);
        assertThat(Json.path(item, "topService")).isNull();
    }

    @Test
    void naoListaBloqueadoNemQuemJaTemAgendamentoFuturoConfirmado() throws Exception {
        String comingBack = customer(tenant, 200), blocked = customer(tenant, 200), heldOnly = customer(tenant, 200);
        for (String c : List.of(comingBack, blocked, heldOnly)) paidVisit(c, ana, cut, 80, 4000);
        appointment(tenant, comingBack, ana.id(), cut, "now() + interval '3 days'", "CONFIRMED");
        // Cancelado no futuro não segura o cliente fora da lista.
        appointment(tenant, heldOnly, ana.id(), cut, "now() + interval '4 days'", "CANCELLED");
        api.json(200, "POST", "/api/customers/" + blocked + "/block", owner, null);

        assertThat(ids(inactive(owner, ""))).contains(heldOnly).doesNotContain(comingBack, blocked);

        api.json(200, "POST", "/api/customers/" + blocked + "/unblock", owner, null);
        assertThat(ids(inactive(owner, ""))).contains(blocked);
    }

    @Test
    void marcarContatadoRegistraQuemEQuandoETiraDaListaPeloPrazo() throws Exception {
        String customer = customer(tenant, 200);
        paidVisit(customer, ana, cut, 80, 4000);

        Object contact = api.json(201, "POST", "/api/customers/" + customer + "/reactivation/contact", ana.token(),
                "{\"note\":\"Chamei no WhatsApp, vai ver a agenda\"}");
        assertThat(Json.path(contact, "contactedByName")).isEqualTo("Ana");
        assertThat(Json.path(contact, "contactedAt")).isNotNull();
        assertThat(Json.path(contact, "note")).isEqualTo("Chamei no WhatsApp, vai ver a agenda");

        // Prazo padrão de novo contato (30 dias): some da lista para ninguém chamar repetido.
        assertThat(ids(inactive(owner, ""))).doesNotContain(customer);
        Object stillThere = find(inactive(owner, "?recontactDays=0"), customer);
        assertThat(Json.path(stillThere, "lastContactedByName")).isEqualTo("Ana");
        assertThat(Json.path(stillThere, "lastContactedAt")).isNotNull();

        // Passado o prazo, volta; e o histórico de contatos fica guardado.
        api.sql("UPDATE reactivation_contacts SET contacted_at = now() - interval '40 days' WHERE customer_id = '" + customer + "'");
        assertThat(ids(inactive(owner, ""))).contains(customer);
        api.json(201, "POST", "/api/customers/" + customer + "/reactivation/contact", owner, null);

        Object status = api.json(200, "GET", "/api/customers/" + customer + "/reactivation", owner, null);
        assertThat(Json.path(status, "optOut")).isEqualTo(false);
        assertThat((List<?>) Json.path(status, "contacts")).hasSize(2);
        assertThat(Json.path(status, "contacts", 0, "contactedByName")).isEqualTo("Dona A");
        assertThat(Json.path(status, "contacts", 0, "note")).isNull();
        assertThat(Json.path(status, "contacts", 1, "contactedByName")).isEqualTo("Ana");
        assertThat(Json.path(status, "lastContactAt")).isEqualTo(Json.path(status, "contacts", 0, "contactedAt"));

        assertError(400, "no máximo 500", "POST", "/api/customers/" + customer + "/reactivation/contact", owner,
                "{\"note\":\"" + "x".repeat(501) + "\"}");
    }

    @Test
    void optOutTiraOClienteDaListaParaSempre() throws Exception {
        String customer = customer(tenant, 200);
        paidVisit(customer, ana, cut, 80, 4000);
        String path = "/api/customers/" + customer + "/reactivation/opt-out";

        assertError(400, "Informe optOut", "PUT", path, owner, "{}");
        Object out = api.json(200, "PUT", path, ana.token(), "{\"optOut\":true}");
        assertThat(Json.path(out, "optOut")).isEqualTo(true);
        assertThat(Json.path(out, "optOutAt")).isNotNull();
        assertThat(Json.path(out, "optOutByName")).isEqualTo("Ana");
        assertThat(Json.path(out, "lastContactAt")).isNull();
        // a ficha lê a situação por este GET
        Object status = api.json(200, "GET", "/api/customers/" + customer + "/reactivation", ana.token(), null);
        assertThat(Json.path(status, "customerId")).isEqualTo(Json.path(out, "customerId"));
        assertThat(Json.path(status, "optOut")).isEqualTo(true);
        assertThat(Json.path(status, "optOutAt")).isNotNull();
        assertThat(Json.path(status, "optOutByName")).isEqualTo("Ana");
        assertThat(Json.path(status, "lastContactAt")).isNull();

        assertThat(ids(inactive(owner, "?recontactDays=0&days=1&includeNeverVisited=true"))).doesNotContain(customer);
        assertError(409, "pediu para não ser chamado", "POST", "/api/customers/" + customer + "/reactivation/contact", owner, null);

        // Só dono ou gerente desfaz.
        assertError(403, "Só o dono ou o gerente", "PUT", path, ana.token(), "{\"optOut\":false}");
        Object back = api.json(200, "PUT", path, owner, "{\"optOut\":false}");
        assertThat(Json.path(back, "optOut")).isEqualTo(false);
        assertThat(Json.path(back, "optOutAt")).isNull();
        assertThat(ids(inactive(owner, ""))).contains(customer);
    }

    @Test
    void profissionalSoVeQuemJaAtendeuEComOsNumerosDele() throws Exception {
        String shared = customer(tenant, 200), onlyBia = customer(tenant, 200), activeWithBia = customer(tenant, 200);
        paidVisit(shared, ana, cut, 100, 4000);
        paidVisit(shared, bia, beard, 80, 9000);
        paidVisit(shared, bia, beard, 70, 9000);
        paidVisit(onlyBia, bia, cut, 90, 5000);
        paidVisit(activeWithBia, ana, cut, 120, 4000);
        paidVisit(activeWithBia, bia, cut, 5, 4000); // não sumiu: continua vindo, com a colega

        List<?> mine = inactive(ana.token(), "");
        assertThat(ids(mine)).contains(shared).doesNotContain(onlyBia, activeWithBia);
        Object item = find(mine, shared);
        assertThat(Json.path(item, "completedVisits")).isEqualTo(1L);
        assertThat(Json.path(item, "totalSpentCents")).isEqualTo(4000L);
        assertThat(Json.path(item, "topService", "serviceName")).isEqualTo("Corte");
        assertThat(Json.path(item, "daysSinceLastVisit")).isEqualTo(70L); // última visita no estabelecimento

        List<?> all = inactive(owner, "");
        assertThat(ids(all)).contains(shared, onlyBia).doesNotContain(activeWithBia);
        assertThat(Json.path(find(all, shared), "completedVisits")).isEqualTo(3L);
        assertThat(Json.path(find(all, shared), "totalSpentCents")).isEqualTo(22000L);
        assertThat(Json.path(find(all, shared), "topService", "serviceName")).isEqualTo("Barba");

        assertError(403, "não é seu", "POST", "/api/customers/" + onlyBia + "/reactivation/contact", ana.token(), null);
        assertError(403, "não é seu", "PUT", "/api/customers/" + onlyBia + "/reactivation/opt-out", ana.token(), "{\"optOut\":true}");
        assertError(403, "não é seu", "GET", "/api/customers/" + onlyBia + "/reactivation", ana.token(), null);
        assertThat(api.send("GET", "/api/customers/inactive", null, null).statusCode()).isEqualTo(401);
    }

    @Test
    void validaParametros() throws Exception {
        assertError(400, "'days' entre 1 e 3650", "GET", "/api/customers/inactive?days=0", owner, null);
        assertError(400, "'recontactDays' entre 0 e 365", "GET", "/api/customers/inactive?recontactDays=-1", owner, null);
        assertError(400, "sort=days ou sort=spent", "GET", "/api/customers/inactive?sort=nome", owner, null);
        assertError(400, "Requisição inválida", "GET", "/api/customers/inactive?days=abc", owner, null);
        assertThat((List<?>) api.json(200, "GET", "/api/customers/inactive?size=1&days=1", owner, null)).hasSizeLessThanOrEqualTo(1);
    }

    @Test
    void outroEstabelecimentoNaoVeNemMexeNosClientes() throws Exception {
        String customerA = customer(tenant, 200);
        paidVisit(customerA, ana, cut, 80, 4000);
        api.json(201, "POST", "/api/customers/" + customerA + "/reactivation/contact", owner, null);

        assertThat(ids((List<?>) api.json(200, "GET", "/api/customers/inactive?days=1&recontactDays=0&includeNeverVisited=true&size=100",
                ownerB, null))).isEmpty();
        assertError(404, "Cliente não encontrado", "POST", "/api/customers/" + customerA + "/reactivation/contact", ownerB, null);
        assertError(404, "Cliente não encontrado", "PUT", "/api/customers/" + customerA + "/reactivation/opt-out", ownerB, "{\"optOut\":true}");
        assertError(404, "Cliente não encontrado", "GET", "/api/customers/" + customerA + "/reactivation", ownerB, null);

        assertThat(api.sqlAsApp("", "SELECT count(*) FROM reactivation_contacts")).isEqualTo("0");
        assertThat(api.sqlAsApp(tenantB, "SELECT count(*) FROM reactivation_contacts")).isEqualTo("0");
        assertThat(Long.parseLong(api.sqlAsApp(tenant, "SELECT count(*) FROM reactivation_contacts"))).isPositive();
    }

    // ------------------------------------------------------------------ apoio

    private static List<?> inactive(String token, String query) throws Exception {
        return (List<?>) api.json(200, "GET", "/api/customers/inactive" + query + (query.isEmpty() ? "?" : "&") + "size=100", token, null);
    }

    private static List<String> ids(List<?> list) {
        return list.stream().map(i -> (String) Json.path(i, "customerId")).toList();
    }

    private static Object find(List<?> list, String customerId) {
        return list.stream().filter(i -> customerId.equals(Json.path(i, "customerId"))).findFirst()
                .orElseThrow(() -> new AssertionError("cliente " + customerId + " não está na lista"));
    }

    private static String service(String name) throws Exception {
        return (String) Json.path(api.json(201, "POST", "/api/catalog/services", owner, "{\"name\":\"" + name + "\"}"), "id");
    }

    private static Staff professional(String name) throws Exception {
        Object created = api.json(201, "POST", "/api/professionals", owner, "{\"displayName\":\"" + name
                + "\",\"email\":\"" + name.toLowerCase() + "@equipe.test\",\"password\":\"senha-segura-1\"}");
        String token = api.app.getBean(JwtService.class).issue(new AuthPrincipal(
                UUID.fromString((String) Json.path(created, "userId")), UUID.fromString(tenant), Role.PROFESSIONAL),
                Duration.ofHours(1));
        api.internalAgenda(owner, (String) Json.path(created, "id"));
        return new Staff((String) Json.path(created, "id"), token);
    }

    private static String customer(String tenantId, int registeredDaysAgo) throws Exception {
        int n = SEQ.incrementAndGet();
        String id = api.sql("INSERT INTO customers(tenant_id, name, phone, created_at) VALUES ('" + tenantId + "', 'Cliente " + n
                + "', '+55119" + String.format("%08d", n) + "', now() - interval '" + registeredDaysAgo + " days') RETURNING id");
        // Com consentimento de marketing: sem ele o cliente é inelegível (coberto em LgpdIntegrationTest).
        api.sql("INSERT INTO customer_consents(tenant_id, customer_id, type, text_version, source) VALUES ('" + tenantId
                + "','" + id + "','MARKETING','teste','PANEL')");
        return id;
    }

    /** Visita concluída e paga há N dias (o pagamento passa pela API, como na vida real). */
    private static void paidVisit(String customer, Staff pro, String serviceId, int daysAgo, int cents) throws Exception {
        String id = visit(customer, pro, serviceId, daysAgo, "CONFIRMED");
        api.json(200, "POST", "/api/appointments/" + id + "/complete", owner, "{\"paidCents\":" + cents + ",\"paymentMethod\":\"PIX\"}");
    }

    private static String visit(String customer, Staff pro, String serviceId, int daysAgo, String status) throws Exception {
        // 1 hora a mais que N dias, para "há N dias" não depender do relógio do teste.
        return appointment(tenant, customer, pro.id(), serviceId, "now() - interval '" + daysAgo + " days 1 hour'", status);
    }

    private static String appointment(String tenantId, String customer, String professional, String serviceId,
                                      String startSql, String status) throws Exception {
        boolean cancelled = "CANCELLED".equals(status);
        return api.sql("INSERT INTO appointments(tenant_id, customer_id, professional_id, service_id, start_at, end_at, "
                + "status, source, duration_min, price_cents" + (cancelled ? ", cancelled_at" : "") + ") VALUES ('"
                + tenantId + "','" + customer + "','" + professional + "','" + serviceId + "'," + startSql + "," + startSql
                + " + interval '30 minutes','" + status + "','PANEL',30,5000" + (cancelled ? ", now()" : "") + ") RETURNING id");
    }

    private static void assertError(int status, String messagePart, String method, String path, String token,
                                    String json) throws Exception {
        var response = api.send(method, path, token, json);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.body()).startsWith("{\"error\":\"").contains(messagePart);
    }
}
