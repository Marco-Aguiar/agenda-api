package com.agenda_api.booking;

import com.agenda_api.TestApi;
import com.agenda_api.appointment.CodeHasher;
import com.agenda_api.common.Json;
import com.agenda_api.scheduling.BrazilHolidays;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Trava de publicação do link público e calendário de disponibilidade, por HTTP, contra banco real. */
class PublicationAndCalendarIntegrationTest {

    record Shop(String token, String tenant, String slug, String service) {}

    static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    static final AtomicInteger SEQ = new AtomicInteger();

    static TestApi api;

    @BeforeAll
    static void start() {
        api = new TestApi();
    }

    @AfterAll
    static void stop() {
        if (api != null) api.close();
    }

    @Test
    void prontidaoApontaCadaItemQueFaltaEOLinkAcompanha() throws Exception {
        Shop s = signup();
        assertMissing(s, "SERVICES", "PROFESSIONALS", "PROFESSIONAL_SETUP", "BUSINESS_HOURS", "WHATSAPP");
        assertThat(bookingEnabled(s)).isFalse();

        String service = service(s, "Corte");
        assertMissing(s, "PROFESSIONALS", "PROFESSIONAL_SETUP", "BUSINESS_HOURS", "WHATSAPP");
        String pro = professional(s);
        assertMissing(s, "PROFESSIONAL_SETUP", "BUSINESS_HOURS", "WHATSAPP");
        offer(s, pro, service, true);
        assertMissing(s, "PROFESSIONAL_SETUP", "BUSINESS_HOURS", "WHATSAPP"); // oferta sem expediente não basta
        windows(s, pro);
        assertMissing(s, "PROFESSIONAL_SETUP", "BUSINESS_HOURS", "WHATSAPP"); // sem fonte da agenda não basta
        api.internalAgenda(s.token(), pro);
        assertMissing(s, "BUSINESS_HOURS", "WHATSAPP");
        api.json(200, "PUT", "/api/tenant/business-hours", s.token(), "[{\"weekday\":1,\"openMin\":480,\"closeMin\":1200}]");
        assertMissing(s, "WHATSAPP");
        // Preencher o id do número à mão não libera mais: só a conexão ativa conta.
        api.json(200, "PUT", "/api/tenant", s.token(), "{\"whatsappPhoneId\":\"wa-pronto\"}");
        api.sql("UPDATE tenants SET whatsapp_phone_id = 'wa-manual-" + s.tenant() + "' WHERE id = '" + s.tenant() + "'");
        assertMissing(s, "WHATSAPP");
        Object connected = api.json(200, "POST", "/api/integrations/whatsapp/connect", s.token(),
                "{\"code\":\"qualquer\",\"wabaId\":\"100000000000001\",\"phoneNumberId\":\"200000000000001\"}");
        assertThat(Json.path(connected, "status")).isEqualTo("CONNECTED");
        assertThat(Json.path(connected, "simulated")).isEqualTo(true);
        assertThat(Json.path(connected, "mode")).isEqualTo("SIMULATED");

        assertMissing(s);
        assertThat(bookingEnabled(s)).isTrue();

        offer(s, pro, service, false);
        assertMissing(s, "PROFESSIONAL_SETUP");
        offer(s, pro, service, true);
        api.json(200, "PUT", "/api/catalog/" + service, s.token(), "{\"active\":false}");
        assertMissing(s, "SERVICES", "PROFESSIONAL_SETUP");
        api.json(200, "PUT", "/api/catalog/" + service, s.token(), "{\"active\":true}");
        api.json(200, "PUT", "/api/professionals/" + pro, s.token(), "{\"active\":false}");
        assertMissing(s, "PROFESSIONALS", "PROFESSIONAL_SETUP");
        api.json(200, "PUT", "/api/professionals/" + pro, s.token(), "{\"active\":true}");
        assertMissing(s);
        assertThat(Json.path(api.json(200, "DELETE", "/api/integrations/whatsapp", s.token(), null), "status"))
                .isEqualTo("DISCONNECTED");
        assertMissing(s, "WHATSAPP");
        assertThat(Json.path(api.json(200, "POST", "/api/integrations/whatsapp/reconnect", s.token(), null), "status"))
                .isEqualTo("CONNECTED");
        assertMissing(s);

        assertThat(api.send("GET", "/api/tenant/readiness", null, null).statusCode()).isEqualTo(401);
    }

    @Test
    void linkNaoLiberadoRecusaSemReservarNemEnviarCodigo() throws Exception {
        Shop s = readyShop();
        String pro = bookableProfessional(s);
        LocalDate day = workDay();
        String phone = phone();
        String held = (String) Json.path(hold(s, pro, day, "09:00", phone, 201), "appointmentId");
        confirm(s, held, phone);
        String token = accessToken(s, phone);
        String pending = (String) Json.path(hold(s, pro, day, "09:30", phone(), 201), "appointmentId");

        api.sql("UPDATE whatsapp_connections SET status = 'ERROR' WHERE tenant_id = '" + s.tenant() + "'");
        String before = counts(s);

        assertThat(bookingEnabled(s)).isFalse();
        assertThat(Json.path(api.json(200, "GET", "/api/public/" + s.slug(), null, null), "name")).isNotNull();
        String base = "/api/public/" + s.slug();
        String query = "?itemId=" + s.service();
        assertLocked("GET", base + "/availability" + query + "&at=" + day + "T10:00", null, null);
        assertLocked("GET", base + "/availability/calendar" + query, null, null);
        assertLocked("POST", base + "/appointments", null, holdJson(s, pro, day, "10:00", phone()));
        assertLocked("POST", base + "/appointments", token, holdJson(s, pro, day, "10:00", phone));
        assertLocked("POST", base + "/appointments/" + pending + "/confirm", null, "{\"code\":\"123456\"}");
        assertLocked("POST", base + "/appointments/" + pending + "/resend-code", null, null);
        assertLocked("POST", base + "/me/code", null, "{\"phone\":\"" + phone + "\"}");
        assertThat(counts(s)).isEqualTo(before);

        // Quem já está identificado continua vendo e cancelando o que marcou.
        api.json(200, "GET", base + "/me/appointments", token, null);
        api.json(200, "POST", base + "/me/appointments/" + held + "/cancel", token, null);
    }

    @Test
    void calendarioMostraCadaSituacaoSemDadosDoCliente() throws Exception {
        Shop s = readyShop();
        String ana = bookableProfessional(s);
        LocalDate day = workDay();
        api.json(201, "POST", "/api/professionals/" + ana + "/exceptions", s.token(),
                "{\"day\":\"" + day + "\",\"kind\":\"OFF\",\"startMin\":660,\"endMin\":720}");
        String phone = phone();
        confirm(s, (String) Json.path(hold(s, ana, day, "09:00", phone, 201), "appointmentId"), phone);
        hold(s, ana, day, "09:30", phone(), 201);
        String expired = (String) Json.path(hold(s, ana, day, "10:00", phone(), 201), "appointmentId");
        api.sql("UPDATE appointments SET hold_expires_at = now() - interval '1 minute' WHERE id = '" + expired + "'");

        Object calendar = calendar(s, "", day, 2);
        assertThat(status(calendar, 0, "09:00")).isEqualTo("BOOKED");
        assertThat(status(calendar, 0, "09:30")).isEqualTo("PENDING");
        assertThat(status(calendar, 0, "10:00")).isEqualTo("FREE"); // reserva vencida
        assertThat(status(calendar, 0, "11:00")).isEqualTo("UNAVAILABLE"); // folga
        assertThat((List<?>) Json.path(calendar, "days")).hasSize(2);
        assertThat(times(calendar, 0)).isEqualTo(times(calendar, 1))
                .containsExactly("09:00", "09:30", "10:00", "10:30", "11:00", "11:30");

        LocalDate yesterday = LocalDate.now(ZONE).minusDays(1);
        assertThat(statuses(calendar(s, "", yesterday, 1), 0)).containsOnly("UNAVAILABLE");
        assertThat(statuses(calendar(s, "", LocalDate.now(ZONE).plusDays(40), 1), 0)).containsOnly("UNAVAILABLE");
        Object defaults = api.json(200, "GET", "/api/public/" + s.slug() + "/availability/calendar?itemId=" + s.service(), null, null);
        assertThat(Json.path(defaults, "from")).isEqualTo(LocalDate.now(ZONE).toString());
        assertThat((List<?>) Json.path(defaults, "days")).hasSize(14);

        String body = api.send("GET", "/api/public/" + s.slug() + "/availability/calendar?itemId=" + s.service()
                + "&from=" + day, null, null).body();
        assertThat(body).doesNotContain("Cliente", phone, "@cli.test", "Corte", ana);

        for (String bad : new String[]{"&days=0", "&days=32", "&from=amanha", "&from=+999999999-01-01"}) {
            assertThat(api.send("GET", "/api/public/" + s.slug() + "/availability/calendar?itemId=" + s.service() + bad,
                    null, null).statusCode()).as(bad).isEqualTo(400);
        }
    }

    @Test
    void qualquerProfissionalUsaAMelhorSituacaoEntreEles() throws Exception {
        Shop s = readyShop();
        String ana = bookableProfessional(s), bia = bookableProfessional(s);
        LocalDate day = workDay();
        String phone = phone();
        confirm(s, (String) Json.path(hold(s, ana, day, "09:00", phone, 201), "appointmentId"), phone);

        assertThat(status(calendar(s, "", day, 1), 0, "09:00")).isEqualTo("FREE");
        assertThat(status(calendar(s, ana, day, 1), 0, "09:00")).isEqualTo("BOOKED");

        hold(s, bia, day, "09:00", phone(), 201);
        // Ninguém livre: a reserva pendente pode vencer, então vale mais que o confirmado.
        assertThat(status(calendar(s, "", day, 1), 0, "09:00")).isEqualTo("PENDING");
        String biaPhone = phone();
        confirm(s, (String) Json.path(hold(s, bia, day, "09:30", biaPhone, 201), "appointmentId"), biaPhone);
        String anaPhone = phone();
        confirm(s, (String) Json.path(hold(s, ana, day, "09:30", anaPhone, 201), "appointmentId"), anaPhone);
        assertThat(status(calendar(s, "", day, 1), 0, "09:30")).isEqualTo("BOOKED");
    }

    @Test
    void umEstabelecimentoNaoVeOCalendarioNemAProntidaoDoOutro() throws Exception {
        Shop a = readyShop(), b = readyShop();
        String ana = bookableProfessional(a);
        bookableProfessional(b);
        LocalDate day = workDay();
        hold(a, ana, day, "09:00", phone(), 201);

        assertThat(statuses(calendar(b, "", day, 1), 0)).containsOnly("FREE");
        String base = "/api/public/" + b.slug() + "/availability/calendar?from=" + day;
        assertThat(api.send("GET", base + "&itemId=" + a.service(), null, null).statusCode()).isEqualTo(404);
        assertThat(api.send("GET", base + "&itemId=" + b.service() + "&professionalId=" + ana, null, null).statusCode())
                .isEqualTo(400);

        api.sql("UPDATE whatsapp_connections SET status = 'ERROR' WHERE tenant_id = '" + a.tenant() + "'");
        assertMissing(a, "WHATSAPP");
        assertMissing(b);
    }

    // ------------------------------------------------------------------ apoio

    private static Shop signup() throws Exception {
        int n = SEQ.incrementAndGet();
        // O limite de cadastros por IP (5/h) é coberto em outro lugar.
        api.app.getBean(StringRedisTemplate.class).execute((RedisCallback<Object>) c -> {
            c.serverCommands().flushDb();
            return null;
        });
        Object a = api.json(201, "POST", "/api/auth/signup", null, "{\"businessName\":\"Loja " + n + "\",\"slug\":\"loja-" + n
                + "\",\"ownerName\":\"Dono\",\"email\":\"dono" + n + "@loja.test\",\"password\":\"senha-segura-0\"}");
        return new Shop((String) Json.path(a, "token"), (String) Json.path(a, "tenantId"), "loja-" + n, null);
    }

    /** Com serviço, WhatsApp e horário de funcionamento; falta só o profissional. */
    private static Shop readyShop() throws Exception {
        Shop s = signup();
        api.enableWhatsAppAndHours(s.tenant());
        return new Shop(s.token(), s.tenant(), s.slug(), service(s, "Corte"));
    }

    private static String service(Shop s, String name) throws Exception {
        return (String) Json.path(api.json(201, "POST", "/api/catalog/services", s.token(), "{\"name\":\"" + name + "\"}"), "id");
    }

    private static String professional(Shop s) throws Exception {
        int n = SEQ.incrementAndGet();
        return (String) Json.path(api.json(201, "POST", "/api/professionals", s.token(), "{\"displayName\":\"Pro " + n
                + "\",\"email\":\"pro" + n + "@equipe.test\",\"password\":\"senha-segura-1\"}"), "id");
    }

    /** Todos os dias das 9h às 12h, serviço de 30 min. */
    private static String bookableProfessional(Shop s) throws Exception {
        String pro = professional(s);
        offer(s, pro, s.service(), true);
        windows(s, pro);
        api.internalAgenda(s.token(), pro);
        return pro;
    }

    private static void offer(Shop s, String pro, String service, boolean active) throws Exception {
        api.json(200, "PUT", "/api/professionals/" + pro + "/services", s.token(), "[{\"serviceId\":\"" + service
                + "\",\"durationMin\":30,\"priceCents\":5000,\"active\":" + active + "}]");
    }

    private static void windows(Shop s, String pro) throws Exception {
        StringBuilder windows = new StringBuilder("[");
        for (int weekday = 0; weekday < 7; weekday++) {
            windows.append(weekday == 0 ? "" : ",").append("{\"weekday\":").append(weekday).append(",\"startMin\":540,\"endMin\":720}");
        }
        api.json(200, "PUT", "/api/professionals/" + pro + "/work-windows", s.token(), windows + "]");
    }

    private static LocalDate workDay() {
        LocalDate day = LocalDate.now(ZONE).plusDays(3);
        while (BrazilHolidays.isNationalHoliday(day)) day = day.plusDays(1);
        return day;
    }

    private static String phone() {
        return "+55119" + String.format("%08d", SEQ.incrementAndGet());
    }

    private static String holdJson(Shop s, String pro, LocalDate day, String time, String phone) {
        return "{\"itemId\":\"" + s.service() + "\",\"professionalId\":\"" + pro + "\",\"at\":\"" + day + "T" + time
                + "\",\"name\":\"Cliente Sigiloso\",\"email\":\"sigilo@cli.test\",\"phone\":\"" + phone + "\"}";
    }

    private static Object hold(Shop s, String pro, LocalDate day, String time, String phone, int status) throws Exception {
        return api.json(status, "POST", "/api/public/" + s.slug() + "/appointments", null, holdJson(s, pro, day, time, phone));
    }

    private static void knownCode(Shop s, String phone) throws Exception {
        api.sql("UPDATE verification_codes SET code_hash = '" + CodeHasher.hash("123456", phone) + "' WHERE phone = '"
                + phone + "' AND tenant_id = '" + s.tenant() + "'");
    }

    private static void confirm(Shop s, String appointment, String phone) throws Exception {
        knownCode(s, phone);
        api.json(200, "POST", "/api/public/" + s.slug() + "/appointments/" + appointment + "/confirm", null,
                "{\"code\":\"123456\"}");
    }

    private static String accessToken(Shop s, String phone) throws Exception {
        api.json(200, "POST", "/api/public/" + s.slug() + "/me/code", null, "{\"phone\":\"" + phone + "\"}");
        knownCode(s, phone);
        return (String) Json.path(api.json(200, "POST", "/api/public/" + s.slug() + "/me/token", null,
                "{\"phone\":\"" + phone + "\",\"code\":\"123456\"}"), "token");
    }

    /** Reservas, códigos e notificações do estabelecimento. */
    private static String counts(Shop s) throws Exception {
        String where = " WHERE tenant_id = '" + s.tenant() + "')";
        return api.sql("SELECT (SELECT count(*) FROM appointments" + where + " || '/' || (SELECT count(*) FROM verification_codes"
                + where + " || '/' || (SELECT count(*) FROM notifications" + where);
    }

    private static void assertLocked(String method, String path, String token, String json) throws Exception {
        HttpResponse<String> response = api.send(method, path, token, json);
        assertThat(response.statusCode()).as(path).isEqualTo(409);
        assertThat(response.body()).as(path).contains("ainda não está liberado");
    }

    private static void assertMissing(Shop s, String... missing) throws Exception {
        Object readiness = api.json(200, "GET", "/api/tenant/readiness", s.token(), null);
        assertThat(Json.path(readiness, "ready")).isEqualTo(missing.length == 0);
        assertThat(Json.path(readiness, "missing")).isEqualTo(List.of(missing));
    }

    private static boolean bookingEnabled(Shop s) throws Exception {
        return (Boolean) Json.path(api.json(200, "GET", "/api/public/" + s.slug(), null, null), "bookingEnabled");
    }

    private static Object calendar(Shop s, String pro, LocalDate from, int days) throws Exception {
        return api.json(200, "GET", "/api/public/" + s.slug() + "/availability/calendar?itemId=" + s.service()
                + "&professionalId=" + pro + "&from=" + from + "&days=" + days, null, null);
    }

    private static List<?> slots(Object calendar, int day) {
        return (List<?>) Json.path(((List<?>) Json.path(calendar, "days")).get(day), "slots");
    }

    private static List<String> times(Object calendar, int day) {
        return slots(calendar, day).stream().map(s -> (String) Json.path(s, "time")).toList();
    }

    private static List<String> statuses(Object calendar, int day) {
        return slots(calendar, day).stream().map(s -> (String) Json.path(s, "status")).toList();
    }

    private static String status(Object calendar, int day, String time) {
        return statuses(calendar, day).get(times(calendar, day).indexOf(time));
    }
}
