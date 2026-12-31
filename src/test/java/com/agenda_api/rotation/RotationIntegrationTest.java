package com.agenda_api.rotation;

import com.agenda_api.TestApi;
import com.agenda_api.appointment.BookingService;
import com.agenda_api.appointment.VerificationService;
import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.JwtService;
import com.agenda_api.auth.Role;
import com.agenda_api.common.Json;
import com.agenda_api.common.tenant.TenantRunner;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Rodízio justo, por HTTP, contra banco real. A fila é do estabelecimento inteiro, então cada teste
 * começa desativando os profissionais dos testes anteriores e cria os seus.
 */
class RotationIntegrationTest {

    static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    static final AtomicInteger SEQ = new AtomicInteger();

    static TestApi api;
    static String owner, tenant, slug, service;
    static String ownerB;
    static Instant firstSlot;

    @BeforeAll
    static void start() throws Exception {
        api = new TestApi();
        Object a = api.json(201, "POST", "/api/auth/signup", null,
                "{\"businessName\":\"Barbearia Rodizio\",\"slug\":\"rodizio\",\"ownerName\":\"Dona A\",\"email\":\"dono@a.test\",\"password\":\"senha-segura-0\"}");
        owner = (String) Json.path(a, "token");
        tenant = (String) Json.path(a, "tenantId");
        slug = "rodizio";
        ownerB = (String) Json.path(api.json(201, "POST", "/api/auth/signup", null,
                "{\"businessName\":\"Outra\",\"ownerName\":\"Dono B\",\"email\":\"dono@b.test\",\"password\":\"senha-segura-0\"}"), "token");
        service = service("Corte");

        // Primeiro dia útil (sem feriado) com expediente: os testes usam os horários desse dia, de 30 em 30 min.
        String probe = professional("Sonda", service);
        api.enableWhatsAppAndHours(tenant);
        for (LocalDate day = LocalDate.now(ZONE).plusDays(2); firstSlot == null; day = day.plusDays(1)) {
            Object availability = api.json(200, "GET", "/api/public/" + slug + "/availability?itemId=" + service
                    + "&at=" + day + "T09:00", null, null);
            if (Boolean.TRUE.equals(Json.path(availability, "available"))) firstSlot = day.atTime(9, 0).atZone(ZONE).toInstant();
        }
        assertThat(probe).isNotNull();
    }

    @AfterAll
    static void stop() {
        if (api != null) api.close();
    }

    @BeforeEach
    void isolate() throws Exception {
        api.sql("UPDATE professionals SET active = false WHERE tenant_id = '" + tenant + "'");
    }

    @Test
    void profissionalEscolhidoNaoContaNoRodizio() throws Exception {
        String ana = professional("Ana", service), bia = professional("Bia", service), caio = professional("Caio", service);

        for (int i = 0; i < 3; i++) {
            Object chosen = book(ana, slot(i), service);
            assertThat(Json.path(chosen, "professionalId")).isEqualTo(ana);
            assertThat(Json.path(chosen, "viaRotation")).isEqualTo(false);
        }
        assertThat(turns()).containsEntry(ana, 0L).containsEntry(bia, 0L).containsEntry(caio, 0L);

        // A fila continua intacta: o primeiro sem preferência vai para quem já era o próximo (Ana).
        assertThat(next()).isEqualTo(ana);
        Object rotated = book(null, slot(3), service);
        assertThat(Json.path(rotated, "professionalId")).isEqualTo(ana);
        assertThat(Json.path(rotated, "viaRotation")).isEqualTo(true);
        assertThat(turns()).containsEntry(ana, 1L).containsEntry(bia, 0L).containsEntry(caio, 0L);
    }

    @Test
    void noveSemPreferenciaComTresElegiveisDaTresParaCadaUm() throws Exception {
        String ana = professional("Ana", service), bia = professional("Bia", service), caio = professional("Caio", service);

        List<String> sequence = new ArrayList<>();
        for (int i = 0; i < 9; i++) sequence.add((String) Json.path(book(null, slot(i), service), "professionalId"));

        assertThat(turns()).containsEntry(ana, 3L).containsEntry(bia, 3L).containsEntry(caio, 3L);
        // Rodada completa antes de alguém repetir.
        assertThat(sequence).containsExactly(ana, bia, caio, ana, bia, caio, ana, bia, caio);
    }

    @Test
    void cancelamentoNaoDevolveAVez() throws Exception {
        String ana = professional("Ana", service), bia = professional("Bia", service);
        Object first = book(null, slot(0), service);
        assertThat(Json.path(first, "professionalId")).isEqualTo(ana);

        api.json(200, "POST", "/api/appointments/" + Json.path(first, "id") + "/cancel", owner, null);

        assertThat(turns()).containsEntry(ana, 1L).containsEntry(bia, 0L);
        // Mesmo horário, agora livre de novo para a Ana: a vez é da Bia.
        assertThat(Json.path(book(null, slot(0), service), "professionalId")).isEqualTo(bia);
        assertThat(api.sql("SELECT rotation_counted_at IS NOT NULL FROM appointments WHERE id = '" + Json.path(first, "id") + "'"))
                .isEqualTo("t");
    }

    @Test
    void quemNaoPodeAtenderEhPuladoSemTravarAFilaNemPerderOLugar() throws Exception {
        String ana = professional("Ana", service), bia = professional("Bia", service), caio = professional("Caio", service);
        String beard = service("Barba");
        offer(caio, service, beard); // só o Caio faz barba

        book(ana, slot(0), service); // Ana, a próxima da fila, está ocupada às 9h (cliente que a escolheu)
        assertThat(next()).isEqualTo(ana);
        assertThat(Json.path(book(null, slot(0), service), "professionalId")).isEqualTo(bia);
        // Ana não perdeu o lugar: no horário seguinte a vez é dela.
        assertThat(Json.path(book(null, slot(1), service), "professionalId")).isEqualTo(ana);
        assertThat(Json.path(book(null, slot(2), service), "professionalId")).isEqualTo(caio);

        // Todos com 1. A próxima seria a Bia, mas ela não faz barba: vai para o único elegível.
        assertThat(next()).isEqualTo(bia);
        assertThat(Json.path(book(null, slot(3), beard), "professionalId")).isEqualTo(caio);
        assertThat(Json.path(book(null, slot(4), service), "professionalId")).isEqualTo(bia);
        assertThat(turns()).containsEntry(ana, 1L).containsEntry(bia, 2L).containsEntry(caio, 2L);

        // Ninguém livre no horário pedido: indisponível como sempre, com sugestão.
        book(bia, slot(5), service);
        book(caio, slot(5), service);
        book(ana, slot(5), service);
        HttpResponse<String> full = bookRaw(null, slot(5), service);
        assertThat(full.statusCode()).isEqualTo(409);
        assertThat(full.body()).contains("conflita com outro agendamento").contains("Próximo horário livre");
    }

    @Test
    void concorrenciaNaoDuplicaVezNemHorario() throws Exception {
        String ana = professional("Ana", service), bia = professional("Bia", service), caio = professional("Caio", service);

        // 6 clientes sem preferência no MESMO horário, 3 barbeiros: 3 entram (um com cada), 3 ficam sem.
        List<HttpResponse<String>> same = parallel(6, i -> bookRaw(null, slot(0), service));
        List<String> winners = same.stream().filter(r -> r.statusCode() == 201)
                .map(r -> (String) Json.path(Json.parse(r.body()), "professionalId")).toList();
        assertThat(winners).containsExactlyInAnyOrder(ana, bia, caio);
        assertThat(same.stream().filter(r -> r.statusCode() == 409)).hasSize(3);
        assertThat(turns()).containsEntry(ana, 1L).containsEntry(bia, 1L).containsEntry(caio, 1L);

        // 6 clientes sem preferência em horários diferentes ao mesmo tempo: ninguém pega a mesma vez.
        List<HttpResponse<String>> spread = parallel(6, i -> bookRaw(null, slot(1 + i), service));
        assertThat(spread).allSatisfy(r -> assertThat(r.statusCode()).as(r.body()).isEqualTo(201));
        assertThat(turns()).containsEntry(ana, 3L).containsEntry(bia, 3L).containsEntry(caio, 3L);

        // Auditoria: o contador confere com os agendamentos que avançaram a fila.
        for (String pro : List.of(ana, bia, caio)) {
            assertThat(api.sql("SELECT count(*) FROM appointments WHERE rotation_counted_at IS NOT NULL AND professional_id = '" + pro + "'"))
                    .isEqualTo("3");
        }
    }

    @Test
    void profissionalNovoEntraNoNivelDeQuemMenosRecebeuENoFimDoEmpate() throws Exception {
        String ana = professional("Ana", service), bia = professional("Bia", service);
        for (int i = 0; i < 6; i++) book(null, slot(i), service);
        assertThat(turns()).containsEntry(ana, 3L).containsEntry(bia, 3L);

        String novo = professional("Novo", service);

        Object item = queue().stream().filter(q -> novo.equals(Json.path(q, "professionalId"))).findFirst().orElseThrow();
        assertThat(Json.path(item, "turns")).isEqualTo(0L);
        assertThat(Json.path(item, "entryCredit")).isEqualTo(3L);
        assertThat(Json.path(item, "position")).isEqualTo(3L);
        assertThat(next()).isEqualTo(ana);

        // Não fura a fila (não recebe os próximos 3 para "alcançar") nem fica para trás: 1 de cada 3.
        List<String> sequence = new ArrayList<>();
        for (int i = 6; i < 12; i++) sequence.add((String) Json.path(book(null, slot(i), service), "professionalId"));
        assertThat(sequence).containsExactly(ana, bia, novo, ana, bia, novo);
    }

    @Test
    void desativadoSaiDaFilaSemPerderHistoricoEVoltaNoNivelAtual() throws Exception {
        String ana = professional("Ana", service), bia = professional("Bia", service), caio = professional("Caio", service);
        for (int i = 0; i < 3; i++) book(null, slot(i), service);

        api.json(200, "PUT", "/api/professionals/" + ana, owner, "{\"active\":false}");
        for (int i = 3; i < 7; i++) {
            assertThat(Json.path(book(null, slot(i), service), "professionalId")).isNotEqualTo(ana);
        }
        Object inactive = queue().stream().filter(q -> ana.equals(Json.path(q, "professionalId"))).findFirst().orElseThrow();
        assertThat(Json.path(inactive, "active")).isEqualTo(false);
        assertThat(Json.path(inactive, "turns")).isEqualTo(1L); // histórico preservado
        assertThat(Json.path(inactive, "next")).isEqualTo(false);
        assertThat(next()).isNotEqualTo(ana);
        assertThat(turns()).containsEntry(bia, 3L).containsEntry(caio, 3L);

        api.json(200, "PUT", "/api/professionals/" + ana, owner, "{\"active\":true}");
        Object back = queue().stream().filter(q -> ana.equals(Json.path(q, "professionalId"))).findFirst().orElseThrow();
        assertThat(Json.path(back, "turns")).isEqualTo(1L);
        assertThat(Json.path(back, "entryCredit")).isEqualTo(2L); // nivelada em 3, como Bia e Caio

        Map<String, Integer> received = new HashMap<>();
        for (int i = 7; i < 10; i++) received.merge((String) Json.path(book(null, slot(i), service), "professionalId"), 1, Integer::sum);
        assertThat(received).containsEntry(ana, 1).containsEntry(bia, 1).containsEntry(caio, 1);
    }

    @Test
    void reservaDoLinkPublicoSoContaNaConfirmacaoEOProfissionalPrometidoEhOQueFica() throws Exception {
        String ana = professional("Ana", service), bia = professional("Bia", service);
        BookingService booking = api.app.getBean(BookingService.class);
        TenantRunner runner = api.app.getBean(TenantRunner.class);
        UUID tenantId = UUID.fromString(tenant);
        UUID item = UUID.fromString(service);

        // Reserva sem preferência: escolhe pela fila, mas ainda não conta.
        AtomicReference<BookingService.HoldResult> first = new AtomicReference<>();
        runner.runAs(tenantId, () -> first.set(booking.hold(item, null, slot(0), "Cliente Um", "um@c.test", "+5511911110001")));
        assertThat(first.get().professionalId().toString()).isEqualTo(ana);
        assertThat(turns()).containsEntry(ana, 0L).containsEntry(bia, 0L);
        assertThat(pendingHolds()).containsEntry(ana, 1L).containsEntry(bia, 0L);

        // A reserva pendente vale como vez provisória: a consulta de horários já mostra a Bia...
        String at = LocalDateTime.ofInstant(slot(1), ZONE).toString();
        Object forecast = api.json(200, "GET", "/api/public/" + slug + "/availability?itemId=" + service + "&at=" + at, null, null);
        assertThat(Json.path(forecast, "exact", "professionalId")).isEqualTo(bia);
        // ...e a reserva seguinte fica mesmo com ela.
        AtomicReference<BookingService.HoldResult> second = new AtomicReference<>();
        runner.runAs(tenantId, () -> second.set(booking.hold(item, null, slot(1), "Cliente Dois", "dois@c.test", "+5511911110002")));
        assertThat(second.get().professionalId().toString()).isEqualTo(bia);

        // Confirmar conta a vez de quem foi prometido na reserva (mesma transação da confirmação).
        runner.runAs(tenantId, () -> {
            String code = api.app.getBean(VerificationService.class).reissue("+5511911110001", first.get().appointmentId());
            assertThat(booking.confirm(first.get().appointmentId(), code).getProfessionalId().toString()).isEqualTo(ana);
        });
        assertThat(turns()).containsEntry(ana, 1L).containsEntry(bia, 0L);
        assertThat(pendingHolds()).containsEntry(ana, 0L).containsEntry(bia, 1L);

        // Reserva que expira sem confirmar não conta e deixa de valer como vez provisória.
        api.sql("UPDATE appointments SET hold_expires_at = now() - interval '1 minute' WHERE id = '" + second.get().appointmentId() + "'");
        assertThat(turns()).containsEntry(bia, 0L);
        assertThat(pendingHolds()).containsEntry(bia, 0L);
        assertThat(next()).isEqualTo(bia);
    }

    @Test
    void filaSoParaDonoEGerenteEIsoladaPorEstabelecimento() throws Exception {
        String ana = professional("Ana", service);
        String anaUser = api.sql("SELECT user_id FROM professionals WHERE id = '" + ana + "'");
        String anaToken = api.app.getBean(JwtService.class).issue(new AuthPrincipal(UUID.fromString(anaUser),
                UUID.fromString(tenant), Role.PROFESSIONAL), Duration.ofHours(1));

        assertThat(api.send("GET", "/api/rotation", anaToken, null).statusCode()).isEqualTo(403);
        assertThat(api.send("GET", "/api/rotation", null, null).statusCode()).isEqualTo(401);
        // Sem dado pessoal: só nome de exibição e contadores.
        assertThat(api.send("GET", "/api/rotation", owner, null).body()).doesNotContain("@", "phone", "email");

        assertThat((List<?>) api.json(200, "GET", "/api/rotation", ownerB, null)).isEmpty();
        assertThat(api.sqlAsApp("", "SELECT count(*) FROM rotation_queue")).isEqualTo("0");
        String tenantB = api.sql("SELECT id FROM tenants WHERE slug <> 'rodizio'");
        assertThat(api.sqlAsApp(tenantB, "SELECT count(*) FROM rotation_queue")).isEqualTo("0");
        assertThat(Long.parseLong(api.sqlAsApp(tenant, "SELECT count(*) FROM rotation_queue"))).isPositive();
    }

    // ------------------------------------------------------------------ apoio

    private static Instant slot(int index) {
        return firstSlot.plus(Duration.ofMinutes(30L * index));
    }

    private static String service(String name) throws Exception {
        return (String) Json.path(api.json(201, "POST", "/api/catalog/services", owner, "{\"name\":\"" + name + "\"}"), "id");
    }

    /** Profissional ativo, com expediente todos os dias das 8h às 20h e o(s) serviço(s) informado(s). */
    private static String professional(String name, String... services) throws Exception {
        String email = "pro" + SEQ.incrementAndGet() + "@equipe.test";
        String id = (String) Json.path(api.json(201, "POST", "/api/professionals", owner,
                "{\"displayName\":\"" + name + "\",\"email\":\"" + email + "\",\"password\":\"senha-segura-1\"}"), "id");
        StringBuilder windows = new StringBuilder("[");
        for (int weekday = 0; weekday < 7; weekday++) {
            windows.append(weekday == 0 ? "" : ",").append("{\"weekday\":").append(weekday).append(",\"startMin\":480,\"endMin\":1200}");
        }
        api.json(200, "PUT", "/api/professionals/" + id + "/work-windows", owner, windows + "]");
        offer(id, services);
        api.internalAgenda(owner, id);
        return id;
    }

    private static void offer(String professional, String... services) throws Exception {
        StringBuilder offers = new StringBuilder("[");
        for (String s : services) {
            offers.append(offers.length() == 1 ? "" : ",").append("{\"serviceId\":\"").append(s)
                    .append("\",\"durationMin\":30,\"priceCents\":5000,\"active\":true}");
        }
        api.json(200, "PUT", "/api/professionals/" + professional + "/services", owner, offers + "]");
    }

    /** Agendamento pelo painel: professional nulo = cliente sem preferência (rodízio). */
    private static HttpResponse<String> bookRaw(String professional, Instant start, String serviceId) throws Exception {
        int n = SEQ.incrementAndGet();
        return api.send("POST", "/api/appointments/manual", owner, "{\"customerName\":\"Cliente " + n
                + "\",\"customerPhone\":\"+55119" + String.format("%08d", n) + "\",\"serviceId\":\"" + serviceId
                + "\",\"startAt\":\"" + start + "\",\"notifyCustomer\":false"
                + (professional == null ? "" : ",\"professionalId\":\"" + professional + "\"") + "}");
    }

    private static Object book(String professional, Instant start, String serviceId) throws Exception {
        HttpResponse<String> response = bookRaw(professional, start, serviceId);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return Json.parse(response.body());
    }

    private static List<?> queue() throws Exception {
        return (List<?>) api.json(200, "GET", "/api/rotation", owner, null);
    }

    private static Map<String, Long> turns() throws Exception {
        return column("turns");
    }

    private static Map<String, Long> pendingHolds() throws Exception {
        return column("pendingHolds");
    }

    private static Map<String, Long> column(String field) throws Exception {
        Map<String, Long> out = new HashMap<>();
        for (Object item : queue()) out.put((String) Json.path(item, "professionalId"), (Long) Json.path(item, field));
        return out;
    }

    private static String next() throws Exception {
        return (String) queue().stream().filter(q -> Boolean.TRUE.equals(Json.path(q, "next")))
                .map(q -> Json.path(q, "professionalId")).findFirst().orElseThrow();
    }

    private interface Call {
        HttpResponse<String> run(int index) throws Exception;
    }

    /** Dispara n chamadas ao mesmo tempo (todas esperam a largada juntas). */
    private static List<HttpResponse<String>> parallel(int n, Call call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<HttpResponse<String>>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int index = i;
                futures.add(pool.submit((Callable<HttpResponse<String>>) () -> {
                    go.await();
                    return call.run(index);
                }));
            }
            go.countDown();
            List<HttpResponse<String>> out = new ArrayList<>();
            for (Future<HttpResponse<String>> f : futures) out.add(f.get());
            return out;
        } finally {
            pool.shutdownNow();
        }
    }
}
