package com.agenda_api.professional;

import com.agenda_api.TestApi;
import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.JwtService;
import com.agenda_api.auth.Role;
import com.agenda_api.bot.BotService;
import com.agenda_api.common.Json;
import com.agenda_api.common.tenant.TenantRunner;
import com.agenda_api.scheduling.BrazilHolidays;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Elegibilidade do profissional pela fonte da agenda (Google, interna ou nenhuma), por HTTP, contra banco real. */
class AgendaSourceIntegrationTest {

    record Shop(String token, String ownerId, String tenant, String slug, String service) {}

    record Pro(String id, String userId, String name, String token) {}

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
    void semFonteDaAgendaNaoApareceNemRecebeMasAEquipeContinuaTrabalhando() throws Exception {
        Shop s = shop();
        Pro ana = professional(s); // sem escolha
        assertThat(Json.path(source(s.token(), ana), "source")).isEqualTo("NONE");
        assertThat(Json.path(source(s.token(), ana), "eligible")).isEqualTo(false);
        assertMissing(s, "PROFESSIONAL_SETUP");
        assertThat(publicProfessionals(s)).isEmpty();

        Pro bia = professional(s);
        api.internalAgenda(s.token(), bia.id());
        assertMissing(s);
        assertThat(publicProfessionals(s)).containsExactly(bia.id());
        Object team = api.json(200, "GET", "/api/professionals", s.token(), null);
        assertThat(((List<?>) team).stream().map(p -> Json.path(p, "id") + ":" + Json.path(p, "agendaSource")))
                .containsExactlyInAnyOrder(ana.id() + ":NONE", bia.id() + ":INTERNAL");

        // Link público: Ana não pode ser escolhida em disponibilidade, calendário nem reserva.
        LocalDate day = workDay();
        String base = "/api/public/" + s.slug();
        String query = "?itemId=" + s.service() + "&professionalId=" + ana.id();
        assertThat(api.send("GET", base + "/availability" + query + "&at=" + day + "T09:00", null, null).statusCode()).isEqualTo(400);
        assertThat(api.send("GET", base + "/availability/calendar" + query, null, null).statusCode()).isEqualTo(400);
        assertThat(api.send("POST", base + "/appointments", null, holdJson(s, ana.id(), day, "09:00")).statusCode()).isEqualTo(400);

        // Rodízio (sem preferência): mesmo com Ana livre, só Bia recebe; com Bia ocupada, ninguém.
        Object first = api.json(201, "POST", base + "/appointments", null, holdJson(s, null, day, "09:00"));
        assertThat(Json.path(first, "professionalId")).isEqualTo(bia.id());
        assertThat(api.send("POST", base + "/appointments", null, holdJson(s, null, day, "09:00")).statusCode()).isEqualTo(409);
        Object anaInQueue = ((List<?>) api.json(200, "GET", "/api/rotation", s.token(), null)).stream()
                .filter(q -> ana.id().equals(Json.path(q, "professionalId"))).findFirst().orElseThrow();
        assertThat(Json.path(anaInQueue, "eligible")).isEqualTo(false);
        assertThat(Json.path(anaInQueue, "next")).isEqualTo(false);

        // Bot: Ana não é oferecida.
        String phone = phone();
        List<String> replies = new ArrayList<>();
        api.app.getBean(TenantRunner.class).runAs(UUID.fromString(s.tenant()), () -> {
            BotService bot = api.app.getBean(BotService.class);
            bot.handle(phone, "Cliente", "oi");
            bot.handle(phone, "Cliente", "1");
            replies.addAll(bot.handle(phone, "Cliente", "1"));
        });
        assertThat(String.join("\n", replies)).contains("Com qual profissional?", bia.name()).doesNotContain(ana.name());

        // Área da equipe: a lista, a agenda e o agendamento manual para a própria Ana seguem funcionando.
        String manual = "{\"customerName\":\"Balcão\",\"customerPhone\":\"" + phone() + "\",\"serviceId\":\"" + s.service()
                + "\",\"professionalId\":\"" + ana.id() + "\",\"startAt\":\"" + day.atTime(10, 0).atZone(ZONE).toInstant()
                + "\",\"notifyCustomer\":false}";
        assertThat(Json.path(api.json(201, "POST", "/api/appointments/manual", s.token(), manual), "professionalId"))
                .isEqualTo(ana.id());
        api.json(200, "GET", "/api/professionals/" + ana.id() + "/work-windows", ana.token(), null);
    }

    @Test
    void declaracaoInternaRegistraQuemEQuandoEPodeSerRevogadaSemApagarNada() throws Exception {
        Shop s = shop(), other = shop();
        Pro ana = professional(s), bia = professional(s);
        LocalDate day = workDay();

        Object declared = api.json(200, "PUT", "/api/professionals/" + ana.id() + "/agenda-source/internal", s.token(), null);
        assertThat(Json.path(declared, "source")).isEqualTo("INTERNAL");
        assertThat(Json.path(declared, "eligible")).isEqualTo(true);
        assertThat(Json.path(declared, "internalDeclaredBy")).isEqualTo(s.ownerId());
        assertThat(Json.path(declared, "internalDeclaredAt")).isNotNull();
        api.internalAgenda(s.token(), ana.id()); // repetir não cria outra declaração
        assertThat(declarations(ana, "")).isEqualTo("1");
        assertMissing(s);

        String appointment = (String) Json.path(api.json(201, "POST", "/api/public/" + s.slug() + "/appointments", null,
                holdJson(s, ana.id(), day, "09:00")), "appointmentId");

        // Outro profissional e outro estabelecimento não mexem na fonte da agenda dela.
        assertThat(api.send("PUT", "/api/professionals/" + ana.id() + "/agenda-source/internal", bia.token(), null).statusCode()).isEqualTo(403);
        assertThat(api.send("DELETE", "/api/professionals/" + ana.id() + "/agenda-source/internal", other.token(), null).statusCode()).isEqualTo(404);
        assertThat(api.send("GET", "/api/professionals/" + ana.id() + "/agenda-source", other.token(), null).statusCode()).isEqualTo(404);
        assertThat(api.sqlAsApp(other.tenant(), "SELECT count(*) FROM professional_agenda_declarations")).isEqualTo("0");
        assertMissing(other, "PROFESSIONALS", "PROFESSIONAL_SETUP");

        // A própria profissional revoga: volta a ficar inelegível, o histórico e a reserva ficam.
        Object revoked = api.json(200, "DELETE", "/api/professionals/" + ana.id() + "/agenda-source/internal", ana.token(), null);
        assertThat(Json.path(revoked, "source")).isEqualTo("NONE");
        assertThat(declarations(ana, " AND revoked_by = '" + ana.userId() + "' AND revoked_reason = 'REVOKED' AND declared_by = '"
                + s.ownerId() + "'")).isEqualTo("1");
        assertMissing(s, "PROFESSIONAL_SETUP");
        assertThat(publicProfessionals(s)).isEmpty();
        assertThat(api.sql("SELECT status FROM appointments WHERE id = '" + appointment + "'")).isEqualTo("HOLD");
        assertThat(api.send("GET", "/api/appointments?from=" + day + "&to=" + day, s.token(), null).statusCode()).isEqualTo(200);

        api.internalAgenda(ana.token(), ana.id()); // ela mesma escolhe de novo
        assertThat(Json.path(source(s.token(), ana), "internalDeclaredBy")).isEqualTo(ana.userId());
        assertThat(declarations(ana, "")).isEqualTo("2");
        assertMissing(s);
    }

    @Test
    void googleConectadoPrevaleceEDesconectarSemDeclararVoltaAInelegivel() throws Exception {
        Shop s = shop();
        Pro ana = professional(s);
        api.internalAgenda(s.token(), ana.id());

        // O que o callback do OAuth faz ao guardar o token: o Google vira a fonte e a declaração deixa de valer.
        api.sql("INSERT INTO integration_tokens(tenant_id, professional_id, provider, access_token) VALUES ('"
                + s.tenant() + "', '" + ana.id() + "', 'google_calendar', 'token-de-teste')");
        api.app.getBean(TenantRunner.class).runAs(UUID.fromString(s.tenant()), () -> api.app.getBean(AgendaSourceService.class)
                .onGoogleConnected(UUID.fromString(ana.id()), UUID.fromString(ana.userId())));

        Object google = source(s.token(), ana);
        assertThat(Json.path(google, "source")).isEqualTo("GOOGLE");
        assertThat(Json.path(google, "googleConnected")).isEqualTo(true);
        assertThat(Json.path(google, "internalDeclaredAt")).isNull();
        assertThat(declarations(ana, " AND revoked_reason = 'GOOGLE_CONNECTED'")).isEqualTo("1");
        assertMissing(s);
        assertThat(api.send("PUT", "/api/professionals/" + ana.id() + "/agenda-source/internal", s.token(), null).statusCode())
                .isEqualTo(409);

        // Desconectou o Google sem declarar a agenda interna: inelegível, e o link fecha (era a única).
        assertThat(api.send("DELETE", "/api/integrations/google/disconnect", ana.token(), null).statusCode()).isEqualTo(204);
        assertThat(Json.path(source(s.token(), ana), "source")).isEqualTo("NONE");
        assertMissing(s, "PROFESSIONAL_SETUP");
        assertThat(publicProfessionals(s)).isEmpty();
        assertThat(api.send("GET", "/api/public/" + s.slug() + "/availability?itemId=" + s.service() + "&at=" + workDay()
                + "T09:00", null, null).statusCode()).isEqualTo(409);
    }

    // ------------------------------------------------------------------ apoio

    /** Com serviço, WhatsApp e horário de funcionamento; falta só o profissional. */
    private static Shop shop() throws Exception {
        int n = SEQ.incrementAndGet();
        // O limite de cadastros por IP (5/h) é coberto em outro lugar.
        api.app.getBean(StringRedisTemplate.class).execute((RedisCallback<Object>) c -> {
            c.serverCommands().flushDb();
            return null;
        });
        Object a = api.json(201, "POST", "/api/auth/signup", null, "{\"businessName\":\"Loja " + n + "\",\"slug\":\"fonte-" + n
                + "\",\"ownerName\":\"Dono\",\"email\":\"dono" + n + "@fonte.test\",\"password\":\"senha-segura-0\"}");
        String token = (String) Json.path(a, "token");
        String tenant = (String) Json.path(a, "tenantId");
        api.enableWhatsAppAndHours(tenant);
        String service = (String) Json.path(api.json(201, "POST", "/api/catalog/services", token, "{\"name\":\"Corte\"}"), "id");
        return new Shop(token, (String) Json.path(a, "userId"), tenant, "fonte-" + n, service);
    }

    /** Ativo, com o serviço e expediente todos os dias das 9h às 12h, mas ainda sem fonte da agenda. */
    private static Pro professional(Shop s) throws Exception {
        int n = SEQ.incrementAndGet();
        String name = "Profissional" + n;
        Object created = api.json(201, "POST", "/api/professionals", s.token(), "{\"displayName\":\"" + name
                + "\",\"email\":\"pro" + n + "@fonte.test\",\"password\":\"senha-segura-1\"}");
        String id = (String) Json.path(created, "id");
        String userId = (String) Json.path(created, "userId");
        api.json(200, "PUT", "/api/professionals/" + id + "/services", s.token(), "[{\"serviceId\":\"" + s.service()
                + "\",\"durationMin\":30,\"priceCents\":5000,\"active\":true}]");
        StringBuilder windows = new StringBuilder("[");
        for (int weekday = 0; weekday < 7; weekday++) {
            windows.append(weekday == 0 ? "" : ",").append("{\"weekday\":").append(weekday).append(",\"startMin\":540,\"endMin\":720}");
        }
        api.json(200, "PUT", "/api/professionals/" + id + "/work-windows", s.token(), windows + "]");
        // Token emitido direto: o login tem limite por IP.
        String token = api.app.getBean(JwtService.class).issue(new AuthPrincipal(UUID.fromString(userId),
                UUID.fromString(s.tenant()), Role.PROFESSIONAL), Duration.ofHours(1));
        return new Pro(id, userId, name, token);
    }

    private static Object source(String token, Pro pro) throws Exception {
        return api.json(200, "GET", "/api/professionals/" + pro.id() + "/agenda-source", token, null);
    }

    private static String declarations(Pro pro, String and) throws Exception {
        return api.sql("SELECT count(*) FROM professional_agenda_declarations WHERE professional_id = '" + pro.id() + "'" + and);
    }

    private static List<String> publicProfessionals(Shop s) throws Exception {
        Object info = api.json(200, "GET", "/api/public/" + s.slug(), null, null);
        return ((List<?>) Json.path(info, "professionals")).stream().map(p -> (String) Json.path(p, "id")).toList();
    }

    private static void assertMissing(Shop s, String... missing) throws Exception {
        assertThat(Json.path(api.json(200, "GET", "/api/tenant/readiness", s.token(), null), "missing")).isEqualTo(List.of(missing));
    }

    private static LocalDate workDay() {
        LocalDate day = LocalDate.now(ZONE).plusDays(3);
        while (BrazilHolidays.isNationalHoliday(day)) day = day.plusDays(1);
        return day;
    }

    private static String phone() {
        return "+55119" + String.format("%08d", SEQ.incrementAndGet());
    }

    private static String holdJson(Shop s, String pro, LocalDate day, String time) {
        return "{\"itemId\":\"" + s.service() + "\"," + (pro == null ? "" : "\"professionalId\":\"" + pro + "\",") + "\"at\":\""
                + day + "T" + time + "\",\"name\":\"Cliente\",\"email\":\"cli@fonte.test\",\"phone\":\"" + phone() + "\"}";
    }
}
