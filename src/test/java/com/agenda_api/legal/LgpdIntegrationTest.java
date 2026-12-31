package com.agenda_api.legal;

import com.agenda_api.TestApi;
import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.JwtService;
import com.agenda_api.auth.Role;
import com.agenda_api.common.Json;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** LGPD por HTTP, contra banco real e com agenda.legal.enforce ligado, como em produção. */
class LgpdIntegrationTest {

    /** Cliente que agendou pelo link público: id, token da área do cliente, agendamento e celular. */
    record Booked(String customerId, String token, String appointmentId, String phone) {}

    static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    static final AtomicInteger SEQ = new AtomicInteger();
    static final String SLUG = "lgpd";

    static TestApi api;
    static String termsVersion, privacyVersion;
    static String owner, ownerId, tenant, service, ana, anaToken, managerToken;
    static String ownerB, tenantB;
    static LocalDateTime firstSlot;

    @BeforeAll
    static void start() throws Exception {
        api = new TestApi(true);
        Object legal = api.json(200, "GET", "/api/legal", null, null);
        termsVersion = (String) Json.path(legal, "terms", "version");
        privacyVersion = (String) Json.path(legal, "privacy", "version");

        Object a = signup("Barbearia LGPD", SLUG, "dono@a.test", true);
        owner = (String) Json.path(a, "token");
        ownerId = (String) Json.path(a, "userId");
        tenant = (String) Json.path(a, "tenantId");
        Object b = signup("Outra Barbearia", "outra", "dono@b.test", true);
        ownerB = (String) Json.path(b, "token");
        tenantB = (String) Json.path(b, "tenantId");

        service = (String) Json.path(api.json(201, "POST", "/api/catalog/services", owner, "{\"name\":\"Corte\"}"), "id");
        Object pro = api.json(201, "POST", "/api/professionals", owner,
                "{\"displayName\":\"Ana\",\"email\":\"ana@equipe.test\",\"password\":\"senha-segura-1\"}");
        ana = (String) Json.path(pro, "id");
        anaToken = staffToken((String) Json.path(pro, "userId"), Role.PROFESSIONAL);
        StringBuilder windows = new StringBuilder("[");
        for (int weekday = 0; weekday < 7; weekday++) {
            windows.append(weekday == 0 ? "" : ",").append("{\"weekday\":").append(weekday).append(",\"startMin\":480,\"endMin\":1200}");
        }
        api.json(200, "PUT", "/api/professionals/" + ana + "/work-windows", owner, windows + "]");
        api.json(200, "PUT", "/api/professionals/" + ana + "/services", owner,
                "[{\"serviceId\":\"" + service + "\",\"durationMin\":30,\"priceCents\":5000,\"active\":true}]");
        api.internalAgenda(owner, ana);
        Object manager = api.json(201, "POST", "/api/auth/managers", owner,
                "{\"name\":\"Gerente\",\"email\":\"gerente@a.test\",\"password\":\"senha-segura-2\"}");
        managerToken = staffToken((String) Json.path(manager, "userId"), Role.MANAGER);

        api.enableWhatsAppAndHours(tenant);

        // Primeiro dia com expediente e sem feriado: cada agendamento do teste usa o próximo horário desse dia.
        for (LocalDate day = LocalDate.now(ZONE).plusDays(2); firstSlot == null; day = day.plusDays(1)) {
            Object availability = api.json(200, "GET", "/api/public/" + SLUG + "/availability?itemId=" + service
                    + "&at=" + day + "T09:00", null, null);
            if (Boolean.TRUE.equals(Json.path(availability, "available"))) firstSlot = day.atTime(9, 0);
        }
    }

    @AfterAll
    static void stop() {
        if (api != null) api.close();
    }

    // ------------------------------------------------------------------ termos

    @Test
    void documentosLegaisSaoPublicosEVersionados() throws Exception {
        Object legal = api.json(200, "GET", "/api/legal", null, null);
        for (String doc : List.of("terms", "privacy")) {
            assertThat((String) Json.path(legal, doc, "version")).isNotBlank();
            assertThat((String) Json.path(legal, doc, "effectiveDate")).isNotBlank();
            assertThat((String) Json.path(legal, doc, "text")).contains("REVISÃO JURÍDICA PENDENTE");
        }
        assertThat((String) Json.path(legal, "transactionalConsent", "version")).isNotBlank();
        assertThat((String) Json.path(legal, "marketingConsent", "text")).isNotBlank();
    }

    @Test
    void aceiteDoCadastroFicaRegistradoComVersaoQuandoEQuem() throws Exception {
        Object status = api.json(200, "GET", "/api/legal/acceptance", owner, null);
        assertThat(Json.path(status, "required")).isEqualTo(false);
        assertThat(Json.path(status, "termsVersion")).isEqualTo(termsVersion);
        assertThat(Json.path(status, "acceptedAt")).isNotNull();
        assertThat(api.sql("SELECT terms_version || '|' || privacy_version FROM terms_acceptances WHERE user_id = '" + ownerId + "'"))
                .isEqualTo(termsVersion + "|" + privacyVersion);
        assertThat(api.sql("SELECT actor_id || '|' || actor_role FROM audit_events WHERE action = 'TERMS_ACCEPTED' AND tenant_id = '" + tenant + "'"))
                .isEqualTo(ownerId + "|OWNER");

        assertError(409, "termos foram atualizados", "POST", "/api/auth/signup", null,
                "{\"businessName\":\"Velha\",\"ownerName\":\"Dono\",\"email\":\"velho@c.test\",\"password\":\"senha-segura-0\","
                        + "\"acceptedTermsVersion\":\"antiga\",\"acceptedPrivacyVersion\":\"" + privacyVersion + "\"}");
        assertThat(api.sql("SELECT count(*) FROM users WHERE email = 'velho@c.test'")).isEqualTo("0");
    }

    @Test
    void semAceiteDaVersaoVigenteODonoFicaBloqueadoAteAceitarEOLinkPublicoSegueAberto() throws Exception {
        // Cadastro sem aceite: mesma situação de quem aceitou uma versão que deixou de ser a vigente.
        Object c = signup("Barbearia Pendente", "pendente", "dono@c.test", false);
        String ownerC = (String) Json.path(c, "token");
        assertBlocked(ownerC);

        api.json(200, "POST", "/api/legal/acceptance", ownerC,
                "{\"termsVersion\":\"" + termsVersion + "\",\"privacyVersion\":\"" + privacyVersion + "\"}");
        api.json(200, "GET", "/api/professionals", ownerC, null);

        // A versão muda: o aceite antigo não vale mais e o dono precisa aceitar de novo.
        api.sql("UPDATE terms_acceptances SET terms_version = 'antiga' WHERE user_id = '" + Json.path(c, "userId") + "'");
        assertBlocked(ownerC);
        assertError(409, "termos foram atualizados", "POST", "/api/legal/acceptance", ownerC,
                "{\"termsVersion\":\"antiga\",\"privacyVersion\":\"" + privacyVersion + "\"}");
        assertError(400, "Informe termsVersion", "POST", "/api/legal/acceptance", ownerC, "{}");
        Object accepted = api.json(200, "POST", "/api/legal/acceptance", ownerC,
                "{\"termsVersion\":\"" + termsVersion + "\",\"privacyVersion\":\"" + privacyVersion + "\"}");
        assertThat(Json.path(accepted, "required")).isEqualTo(false);
        api.json(200, "GET", "/api/professionals", ownerC, null);
        assertThat(api.sql("SELECT count(*) FROM terms_acceptances WHERE user_id = '" + Json.path(c, "userId") + "'")).isEqualTo("2");

        // Só o dono aceita; a equipe não é bloqueada.
        assertError(403, "Sem permissão", "GET", "/api/legal/acceptance", anaToken, null);
        assertThat(api.send("GET", "/api/legal/acceptance", null, null).statusCode()).isEqualTo(401);
    }

    private static void assertBlocked(String ownerToken) throws Exception {
        assertError(428, "Aceite os termos", "GET", "/api/professionals", ownerToken, null);
        assertError(428, "Aceite os termos", "GET", "/api/customers", ownerToken, null);
        // Continua podendo ver quem é, ler os termos e consultar o aceite; e o cliente final agenda normalmente.
        api.json(200, "GET", "/api/auth/me", ownerToken, null);
        assertThat(Json.path(api.json(200, "GET", "/api/legal/acceptance", ownerToken, null), "required")).isEqualTo(true);
        api.json(200, "GET", "/api/legal", null, null);
        api.json(200, "GET", "/api/public/pendente", null, null);
    }

    // ----------------------------------------------------------- consentimento

    @Test
    void consentimentoTransacionalEhExigidoParaAgendarEIndependeDoMarketing() throws Exception {
        String phone = phone();
        assertError(400, "aceite receber as mensagens", "POST", "/api/public/" + SLUG + "/appointments", null,
                holdJson("Carla Souza", phone, null, true));

        // Reserva feita, mas o /confirm sem o aceite não confirma nem grava nada.
        String held = (String) Json.path(api.json(201, "POST", "/api/public/" + SLUG + "/appointments", null,
                holdJson("Carla Souza", phone, true, null)), "appointmentId");
        assertError(400, "aceite receber as mensagens", "POST", "/api/public/" + SLUG + "/appointments/" + held + "/confirm",
                null, "{\"code\":\"" + code(held) + "\"}");
        assertThat(api.sql("SELECT status FROM appointments WHERE id = '" + held + "'")).isEqualTo("HOLD");
        assertThat(api.sql("SELECT count(*) FROM customer_consents")).as("nada gravado antes de provar o celular")
                .isEqualTo(api.sql("SELECT count(*) FROM customer_consents WHERE customer_id <> (SELECT customer_id FROM appointments WHERE id = '" + held + "')"));

        Object confirmed = api.json(200, "POST", "/api/public/" + SLUG + "/appointments/" + held + "/confirm", null,
                "{\"code\":\"" + code(held) + "\",\"transactionalConsent\":true}");
        String token = (String) Json.path(confirmed, "token");
        String customer = api.sql("SELECT customer_id FROM appointments WHERE id = '" + held + "'");

        Object mine = api.json(200, "GET", "/api/public/" + SLUG + "/me/consents", token, null);
        assertThat(Json.path(mine, "transactional")).isEqualTo(true);
        assertThat(Json.path(mine, "marketing")).isEqualTo(false);
        assertThat(Json.path(mine, "history", 0, "type")).isEqualTo("TRANSACTIONAL");
        assertThat(Json.path(mine, "history", 0, "textVersion")).isNotNull();
        assertThat(Json.path(mine, "history", 0, "source")).isEqualTo("LINK");
        assertThat(Json.path(mine, "history", 0, "grantedAt")).isNotNull();

        // Mensagem transacional de confirmação sai mesmo sem consentimento de marketing.
        assertThat(api.sql("SELECT count(*) FROM notifications WHERE type = 'BOOKING_CONFIRMED' AND recipient_customer_id = '"
                + customer + "'")).isEqualTo("1");

        // Já identificado e com o transacional vigente: agenda de novo sem precisar aceitar outra vez.
        Object again = api.json(201, "POST", "/api/public/" + SLUG + "/appointments", token, holdJson(null, null, null, null));
        assertThat(Json.path(again, "confirmed")).isEqualTo(true);

        // O próprio cliente autoriza e depois cancela o marketing; o transacional não muda.
        Object granted = api.json(200, "PUT", "/api/public/" + SLUG + "/me/consents/marketing", token, "{\"granted\":true}");
        assertThat(Json.path(granted, "marketing")).isEqualTo(true);
        Object revoked = api.json(200, "PUT", "/api/public/" + SLUG + "/me/consents/marketing", token, "{\"granted\":false}");
        assertThat(Json.path(revoked, "marketing")).isEqualTo(false);
        assertThat(Json.path(revoked, "transactional")).isEqualTo(true);
        assertThat(Json.path(revoked, "history", 0, "revokedAt")).isNotNull();
        assertThat(Json.path(revoked, "history", 0, "revokedSource")).isEqualTo("LINK");
        assertError(400, "Informe granted", "PUT", "/api/public/" + SLUG + "/me/consents/marketing", token, "{}");

        assertThat(api.sql("SELECT string_agg(action, ',' ORDER BY created_at) FROM audit_events WHERE customer_id = '" + customer + "'"))
                .isEqualTo("CONSENT_GRANTED,CONSENT_GRANTED,CONSENT_REVOKED");
        assertThat(api.sql("SELECT DISTINCT actor_role FROM audit_events WHERE customer_id = '" + customer + "'")).isEqualTo("CUSTOMER");
    }

    @Test
    void marketingMarcadoNoAgendamentoFicaRegistradoComVersaoEOrigem() throws Exception {
        Booked b = book("Diego Lima", true);
        Object status = api.json(200, "GET", "/api/customers/" + b.customerId() + "/consents", owner, null);
        assertThat(Json.path(status, "transactional")).isEqualTo(true);
        assertThat(Json.path(status, "marketing")).isEqualTo(true);
        assertThat(api.sql("SELECT text_version || '|' || source FROM customer_consents WHERE type = 'MARKETING' AND customer_id = '"
                + b.customerId() + "'")).isEqualTo(Json.path(api.json(200, "GET", "/api/legal", null, null), "marketingConsent", "version") + "|LINK");
    }

    // -------------------------------------------------------------- reativação

    @Test
    void semMarketingOuComOptOutOClienteNaoEhElegivelParaReativacao() throws Exception {
        String without = sqlCustomer(tenant, "Sem Consentimento"), with = sqlCustomer(tenant, "Com Consentimento");
        String list = "/api/customers/inactive?days=1&includeNeverVisited=true&recontactDays=0&size=100";

        // Só dono ou gerente registra consentimento pelo painel; profissional nem vê cliente que não atendeu.
        api.json(200, "PUT", "/api/customers/" + with + "/consents/marketing", managerToken, "{\"granted\":true}");
        assertError(403, "não é seu", "PUT", "/api/customers/" + with + "/consents/marketing", anaToken, "{\"granted\":true}");
        assertError(400, "Informe granted", "PUT", "/api/customers/" + with + "/consents/marketing", owner, "{}");
        assertThat(api.sql("SELECT source || '|' || (granted_by IS NOT NULL) FROM customer_consents WHERE customer_id = '" + with + "'"))
                .isEqualTo("PANEL|true");

        List<?> all = (List<?>) api.json(200, "GET", list, owner, null);
        assertThat(Json.path(find(all, without), "eligible")).isEqualTo(false);
        assertThat(Json.path(find(all, without), "marketingConsent")).isEqualTo(false);
        assertThat(Json.path(find(all, with), "eligible")).isEqualTo(true);
        assertThat(ids((List<?>) api.json(200, "GET", list + "&eligibleOnly=true", owner, null))).contains(with).doesNotContain(without);

        assertError(409, "não autorizou contato", "POST", "/api/customers/" + without + "/reactivation/contact", owner, null);
        api.json(201, "POST", "/api/customers/" + with + "/reactivation/contact", owner, null);

        // Opt-out de reativação é revogação de marketing: sai da lista e o consentimento deixa de valer.
        api.json(200, "PUT", "/api/customers/" + with + "/reactivation/opt-out", owner, "{\"optOut\":true}");
        Object status = api.json(200, "GET", "/api/customers/" + with + "/consents", owner, null);
        assertThat(Json.path(status, "marketing")).isEqualTo(false);
        assertThat(Json.path(status, "history", 0, "revokedSource")).isEqualTo("PANEL");
        assertThat(ids((List<?>) api.json(200, "GET", list, owner, null))).doesNotContain(with);

        // Desfazer o opt-out não devolve o consentimento: continua inelegível até o cliente consentir de novo.
        api.json(200, "PUT", "/api/customers/" + with + "/reactivation/opt-out", owner, "{\"optOut\":false}");
        assertThat(Json.path(find((List<?>) api.json(200, "GET", list, owner, null), with), "eligible")).isEqualTo(false);
        assertError(409, "não autorizou contato", "POST", "/api/customers/" + with + "/reactivation/contact", owner, null);

        // Novo consentimento desfaz um opt-out em vigor.
        api.json(200, "PUT", "/api/customers/" + with + "/reactivation/opt-out", owner, "{\"optOut\":true}");
        api.json(200, "PUT", "/api/customers/" + with + "/consents/marketing", owner, "{\"granted\":true}");
        assertThat(Json.path(api.json(200, "GET", "/api/customers/" + with + "/reactivation", owner, null), "optOut")).isEqualTo(false);
        assertThat(Json.path(find((List<?>) api.json(200, "GET", list, owner, null), with), "eligible")).isEqualTo(true);
    }

    // -------------------------------------------------------------- exportação

    @Test
    void exportacaoTrazOsDadosDoClienteSemSegredoNemDadoDeOutroTenant() throws Exception {
        Booked b = book("Elisa Prado", true);
        String paid = pastAppointment(b.customerId(), 20, "CONFIRMED");
        api.json(200, "POST", "/api/appointments/" + paid + "/complete", owner, "{\"paidCents\":4000,\"paymentMethod\":\"PIX\"}");
        String missed = pastAppointment(b.customerId(), 10, "CONFIRMED");
        api.json(200, "POST", "/api/appointments/" + missed + "/no-show", owner, null);
        api.sql("UPDATE appointments SET start_at = start_at - interval '60 days', end_at = end_at - interval '60 days' WHERE id = '"
                + b.appointmentId() + "'"); // o agendamento do link vira visita antiga, para o contato de reativação
        api.json(201, "POST", "/api/customers/" + b.customerId() + "/reactivation/contact", owner, "{\"note\":\"Liguei na terça\"}");
        String other = sqlCustomer(tenantB, "Segredo Do Vizinho");

        var response = api.send("GET", "/api/customers/" + b.customerId() + "/export", managerToken, null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        Object export = Json.parse(response.body());
        assertThat(Json.path(export, "exportedAt")).isNotNull();
        assertThat(Json.path(export, "customer", "name")).isEqualTo("Elisa Prado");
        assertThat(Json.path(export, "customer", "phone")).isEqualTo(b.phone());
        assertThat(Json.path(export, "customer", "email")).isEqualTo("cliente@exemplo.test");
        assertThat((List<?>) Json.path(export, "consents")).hasSize(2);
        assertThat((List<?>) Json.path(export, "appointments")).hasSize(3);
        assertThat(Json.path(export, "appointments", 0, "serviceName")).isEqualTo("Corte");
        assertThat(Json.path(export, "appointments", 0, "professionalName")).isEqualTo("Ana");
        assertThat((List<?>) Json.path(export, "payments")).hasSize(1);
        assertThat(Json.path(export, "payments", 0, "paidCents")).isEqualTo(4000L);
        assertThat(Json.path(export, "payments", 0, "method")).isEqualTo("PIX");
        assertThat(Json.path(export, "absences", "count")).isEqualTo(1L);
        assertThat(Json.path(export, "absences", "appointments", 0, "id")).isEqualTo(missed);
        assertThat(Json.path(export, "reactivation", "optOut")).isEqualTo(false);
        assertThat(Json.path(export, "reactivation", "contacts", 0, "note")).isEqualTo("Liguei na terça");

        String body = response.body().toLowerCase();
        assertThat(body).doesNotContain("hash", "token", "password", "secret", "\"code", "segredo do vizinho", tenantB, other);
        assertThat(body).doesNotContain(api.sql("SELECT code_hash FROM verification_codes WHERE phone = '" + b.phone() + "' LIMIT 1"));

        // Auditoria: quem, quando, cliente e estabelecimento.
        assertThat(api.sql("SELECT actor_role || '|' || tenant_id || '|' || (created_at IS NOT NULL) FROM audit_events "
                + "WHERE action = 'CUSTOMER_EXPORTED' AND customer_id = '" + b.customerId() + "'")).isEqualTo("MANAGER|" + tenant + "|true");
        List<?> trail = (List<?>) api.json(200, "GET", "/api/audit?customerId=" + b.customerId(), owner, null);
        assertThat(trail.stream().map(e -> Json.path(e, "action")).toList()).contains("CUSTOMER_EXPORTED", "CONSENT_GRANTED");
        assertError(403, "Sem permissão", "GET", "/api/audit", managerToken, null);
        assertThat((List<?>) api.json(200, "GET", "/api/audit?customerId=" + b.customerId(), ownerB, null)).isEmpty();

        // Profissional não exporta, nem cliente que ele atendeu; outro estabelecimento recebe 404.
        assertError(403, "Sem permissão", "GET", "/api/customers/" + b.customerId() + "/export", anaToken, null);
        assertError(404, "Cliente não encontrado", "GET", "/api/customers/" + b.customerId() + "/export", ownerB, null);
        assertError(404, "Cliente não encontrado", "GET", "/api/customers/" + b.customerId() + "/consents", ownerB, null);
        assertError(404, "Cliente não encontrado", "PUT", "/api/customers/" + b.customerId() + "/consents/marketing", ownerB, "{\"granted\":false}");
        assertThat(api.send("GET", "/api/customers/" + b.customerId() + "/export", null, null).statusCode()).isEqualTo(401);
    }

    // ---------------------------------------------------------------- exclusão

    @Test
    void exclusaoAnonimizaCancelaOFuturoEPreservaOFinanceiroSemDadoPessoal() throws Exception {
        Booked b = book("Zuleica Antunes", true);
        String paid = pastAppointment(b.customerId(), 60, "CONFIRMED");
        api.json(200, "POST", "/api/appointments/" + paid + "/complete", owner, "{\"paidCents\":4000,\"paymentMethod\":\"PIX\"}");
        api.json(201, "POST", "/api/customers/" + b.customerId() + "/reactivation/contact", owner, "{\"note\":\"Zuleica pediu retorno\"}");
        String path = "/api/customers/" + b.customerId() + "/anonymize";

        // Só o dono exclui: nem profissional que atende o cliente, nem gerente, nem outro estabelecimento.
        assertError(403, "Sem permissão", "POST", path, anaToken, null);
        assertError(403, "Sem permissão", "POST", path, managerToken, null);
        assertError(404, "Cliente não encontrado", "POST", path, ownerB, null);
        assertError(400, "no máximo 500", "POST", path, owner, "{\"reason\":\"" + "x".repeat(501) + "\"}");
        assertThat(api.sql("SELECT name FROM customers WHERE id = '" + b.customerId() + "'")).isEqualTo("Zuleica Antunes");

        Object result = api.json(200, "POST", path, owner, "{\"reason\":\"Pedido da titular no balcão\"}");
        assertThat(Json.path(result, "cancelledAppointments")).isEqualTo(1L);
        assertThat(Json.path(result, "anonymizedAt")).isNotNull();

        // Dados pessoais removidos do cadastro e dos textos livres.
        assertThat(api.sql("SELECT name || '|' || (phone IS NULL) || '|' || (email IS NULL) || '|' || (phone_verified_at IS NULL) "
                + "FROM customers WHERE id = '" + b.customerId() + "'")).isEqualTo("Cliente removido|true|true|true");
        assertThat(api.sql("SELECT count(*) FROM reactivation_contacts WHERE customer_id = '" + b.customerId() + "' AND note IS NOT NULL")).isEqualTo("0");
        assertThat(api.sql("SELECT count(*) FROM verification_codes WHERE phone = '" + b.phone() + "'")).isEqualTo("0");
        assertThat(api.sql("SELECT count(*) FROM customer_consents WHERE customer_id = '" + b.customerId() + "' AND revoked_at IS NULL")).isEqualTo("0");

        // Futuro cancelado; nenhuma mensagem pendente e nenhum texto de notificação com o nome.
        assertThat(api.sql("SELECT status FROM appointments WHERE id = '" + b.appointmentId() + "'")).isEqualTo("CANCELLED");
        String ofCustomer = "(recipient_customer_id = '" + b.customerId() + "' OR appointment_id IN (SELECT id FROM appointments WHERE customer_id = '" + b.customerId() + "'))";
        assertThat(Long.parseLong(api.sql("SELECT count(*) FROM notifications WHERE " + ofCustomer))).isPositive();
        assertThat(api.sql("SELECT count(*) FROM notifications WHERE " + ofCustomer
                + " AND (status = 'PENDING' OR message ILIKE '%zuleica%' OR template_parameters::text ILIKE '%zuleica%')")).isEqualTo("0");

        // Financeiro e comissão intactos, agora sem identificação.
        assertThat(api.sql("SELECT paid_cents FROM appointment_payments WHERE appointment_id = '" + paid + "' AND superseded_at IS NULL")).isEqualTo("4000");
        String history = api.send("GET", "/api/customers/" + b.customerId() + "/appointments", owner, null).body();
        assertThat(history).contains("Cliente removido", paid).doesNotContain("Zuleica", b.phone());
        String export = api.send("GET", "/api/customers/" + b.customerId() + "/export", owner, null).body();
        assertThat(export).contains("\"paidCents\":4000").doesNotContain("Zuleica", b.phone(), "cliente@exemplo.test");

        // Some das listas e não pode mais ser contatado.
        assertThat(api.send("GET", "/api/customers?search=removido", owner, null).body()).doesNotContain(b.customerId());
        assertThat(ids((List<?>) api.json(200, "GET", "/api/customers/inactive?days=1&includeNeverVisited=true&recontactDays=0&size=100",
                owner, null))).doesNotContain(b.customerId());
        assertError(409, "não autorizou contato", "POST", "/api/customers/" + b.customerId() + "/reactivation/contact", owner, null);
        assertError(404, "Cliente não encontrado", "PUT", "/api/customers/" + b.customerId() + "/consents/marketing", owner, "{\"granted\":true}");

        // A área do cliente com o token antigo deixa de funcionar, e o celular antigo não abre sessão.
        assertThat(api.send("GET", "/api/public/" + SLUG + "/me", b.token(), null).statusCode()).isEqualTo(401);
        assertThat(api.send("GET", "/api/public/" + SLUG + "/me/appointments", b.token(), null).statusCode()).isEqualTo(401);
        assertThat(api.send("GET", "/api/public/" + SLUG + "/me/consents", b.token(), null).statusCode()).isEqualTo(401);
        assertError(409, "cadastro foi excluído", "POST", "/api/public/" + SLUG + "/appointments", b.token(), holdJson(null, null, true, null));
        assertError(400, "Código inválido", "POST", "/api/public/" + SLUG + "/me/token", null,
                "{\"phone\":\"" + b.phone() + "\",\"code\":\"000000\"}");

        // Auditoria: quem pediu, quando e o motivo. E a trilha não pode ser reescrita.
        assertThat(api.sql("SELECT actor_id || '|' || actor_role || '|' || detail FROM audit_events WHERE action = 'CUSTOMER_ANONYMIZED' "
                + "AND customer_id = '" + b.customerId() + "'")).isEqualTo(ownerId + "|OWNER|agendamentos cancelados=1 motivo=Pedido da titular no balcão");
        assertThatThrownBy(() -> api.sql("UPDATE audit_events SET detail = 'x'")).hasMessageContaining("auditoria não pode ser alterada");
        assertThatThrownBy(() -> api.sql("DELETE FROM audit_events")).hasMessageContaining("auditoria não pode ser alterada");

        assertError(409, "já foi excluído", "POST", path, owner, null);

        // Agendar de novo com o mesmo celular cria um cadastro novo, sem ligação com o antigo.
        Booked fresh = book("Zuleica Antunes", b.phone(), false);
        assertThat(fresh.customerId()).isNotEqualTo(b.customerId());
    }

    @Test
    void tabelasNovasSaoIsoladasPorEstabelecimento() throws Exception {
        book("Fabio Reis", true);
        for (String table : List.of("terms_acceptances", "customer_consents", "audit_events")) {
            assertThat(api.sqlAsApp("", "SELECT count(*) FROM " + table)).as(table).isEqualTo("0");
            assertThat(Long.parseLong(api.sqlAsApp(tenant, "SELECT count(*) FROM " + table))).as(table).isPositive();
            assertThat(api.sqlAsApp(tenantB, "SELECT count(*) FROM " + table + " WHERE tenant_id <> '" + tenantB + "'")).as(table).isEqualTo("0");
        }
        assertThat(api.sqlAsApp(tenantB, "SELECT count(*) FROM customer_consents")).isEqualTo("0");
    }

    // ------------------------------------------------------------------ apoio

    private static Object signup(String business, String slug, String email, boolean accept) throws Exception {
        return api.json(201, "POST", "/api/auth/signup", null, "{\"businessName\":\"" + business + "\",\"slug\":\"" + slug
                + "\",\"ownerName\":\"Dono\",\"email\":\"" + email + "\",\"password\":\"senha-segura-0\""
                + (accept ? ",\"acceptedTermsVersion\":\"" + termsVersion + "\",\"acceptedPrivacyVersion\":\"" + privacyVersion + "\"" : "")
                + "}");
    }

    private static String staffToken(String userId, Role role) {
        return api.app.getBean(JwtService.class).issue(
                new AuthPrincipal(UUID.fromString(userId), UUID.fromString(tenant), role), Duration.ofHours(1));
    }

    private static String phone() {
        return "+55119" + String.format("%08d", SEQ.incrementAndGet());
    }

    /** Corpo da reserva no próximo horário livre do dia de teste. Campos nulos ficam de fora. */
    private static String holdJson(String name, String phone, Boolean transactional, Boolean marketing) {
        String at = firstSlot.plusMinutes(30L * SEQ.incrementAndGet()).toString();
        return "{\"itemId\":\"" + service + "\",\"professionalId\":\"" + ana + "\",\"at\":\"" + at + "\""
                + (name == null ? "" : ",\"name\":\"" + name + "\",\"email\":\"cliente@exemplo.test\",\"phone\":\"" + phone + "\"")
                + (transactional == null ? "" : ",\"transactionalConsent\":" + transactional)
                + (marketing == null ? "" : ",\"marketingConsent\":" + marketing) + "}";
    }

    /** O código só existe em claro nos parâmetros do template da notificação. */
    private static String code(String appointmentId) throws Exception {
        return api.sql("SELECT template_parameters->>0 FROM notifications WHERE type = 'VERIFICATION_CODE' AND appointment_id = '"
                + appointmentId + "' ORDER BY created_at DESC LIMIT 1");
    }

    private static Booked book(String name, boolean marketing) throws Exception {
        return book(name, phone(), marketing);
    }

    /** Fluxo completo do link público: reserva, código e confirmação com os consentimentos. */
    private static Booked book(String name, String phone, boolean marketing) throws Exception {
        String id = (String) Json.path(api.json(201, "POST", "/api/public/" + SLUG + "/appointments", null,
                holdJson(name, phone, true, marketing)), "appointmentId");
        Object confirmed = api.json(200, "POST", "/api/public/" + SLUG + "/appointments/" + id + "/confirm", null,
                "{\"code\":\"" + code(id) + "\",\"transactionalConsent\":true,\"marketingConsent\":" + marketing + "}");
        return new Booked(api.sql("SELECT customer_id FROM appointments WHERE id = '" + id + "'"),
                (String) Json.path(confirmed, "token"), id, phone);
    }

    private static String sqlCustomer(String tenantId, String name) throws Exception {
        return api.sql("INSERT INTO customers(tenant_id, name, phone, created_at) VALUES ('" + tenantId + "', '" + name
                + "', '" + phone() + "', now() - interval '200 days') RETURNING id");
    }

    private static String pastAppointment(String customer, int daysAgo, String status) throws Exception {
        String start = "now() - interval '" + daysAgo + " days 1 hour'";
        return api.sql("INSERT INTO appointments(tenant_id, customer_id, professional_id, service_id, start_at, end_at, "
                + "status, source, duration_min, price_cents) VALUES ('" + tenant + "','" + customer + "','" + ana + "','"
                + service + "'," + start + "," + start + " + interval '30 minutes','" + status + "','PANEL',30,5000) RETURNING id");
    }

    private static List<String> ids(List<?> list) {
        return list.stream().map(i -> (String) Json.path(i, "customerId")).toList();
    }

    private static Object find(List<?> list, String customerId) {
        return list.stream().filter(i -> customerId.equals(Json.path(i, "customerId"))).findFirst()
                .orElseThrow(() -> new AssertionError("cliente " + customerId + " não está na lista"));
    }

    private static void assertError(int status, String messagePart, String method, String path, String token,
                                    String json) throws Exception {
        var response = api.send(method, path, token, json);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.body()).startsWith("{\"error\":\"").contains(messagePart);
    }
}
