package com.agenda_api.finance;

import com.agenda_api.TestApi;
import com.agenda_api.appointment.AppointmentService;
import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.JwtService;
import com.agenda_api.auth.Role;
import com.agenda_api.common.Json;
import com.agenda_api.common.tenant.TenantRunner;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Veio/pagou, comissão, relatório financeiro e ficha do cliente, por HTTP, contra banco real.
 * Cada teste usa profissionais, clientes e uma janela de datas só dele, então a ordem não importa.
 */
class FinanceIntegrationTest {

    record Staff(String id, String token) {}

    static TestApi api;
    static String ownerA, tenantA, serviceA, serviceA2;
    static String ownerB, tenantB;
    static final AtomicInteger SEQ = new AtomicInteger();
    static final AtomicInteger WINDOWS = new AtomicInteger();

    @BeforeAll
    static void start() throws Exception {
        api = new TestApi();
        Object a = api.json(201, "POST", "/api/auth/signup", null,
                "{\"businessName\":\"Barbearia A\",\"ownerName\":\"Dona A\",\"email\":\"dono@a.test\",\"password\":\"senha-segura-0\"}");
        ownerA = (String) Json.path(a, "token");
        tenantA = (String) Json.path(a, "tenantId");
        Object b = api.json(201, "POST", "/api/auth/signup", null,
                "{\"businessName\":\"Barbearia B\",\"ownerName\":\"Dono B\",\"email\":\"dono@b.test\",\"password\":\"senha-segura-0\"}");
        ownerB = (String) Json.path(b, "token");
        tenantB = (String) Json.path(b, "tenantId");
        serviceA = service(ownerA, "Corte");
        serviceA2 = service(ownerA, "Barba");
    }

    @AfterAll
    static void stop() {
        if (api != null) api.close();
    }

    // ------------------------------------------------------------------ veio/pagou e comissão

    @Test
    void concluirComPagamentoGravaSnapshotDaComissao() throws Exception {
        LocalDate day = window();
        Staff pro = professional(ownerA, "40");
        String appointment = appointment(tenantA, pro.id(), customer(tenantA), serviceA, day, "CONFIRMED", 5000);

        Object view = api.json(200, "POST", "/api/appointments/" + appointment + "/complete", pro.token(),
                "{\"attended\":true,\"paidCents\":4550,\"paymentMethod\":\"PIX\"}");
        assertThat(Json.path(view, "status")).isEqualTo("COMPLETED");
        assertThat(Json.path(view, "paymentStatus")).isEqualTo("PAID");
        assertThat(Json.path(view, "paidCents")).isEqualTo(4550L);
        assertThat(Json.path(view, "paymentMethod")).isEqualTo("PIX");
        assertThat(Json.path(view, "priceCents")).isEqualTo(5000L); // preço do serviço não muda

        Object history = api.json(200, "GET", "/api/appointments/" + appointment + "/payments", ownerA, null);
        assertThat((List<?>) history).hasSize(1);
        assertThat(num(history, 0, "commissionPercent")).isEqualTo(40.0);
        assertThat(Json.path(history, 0, "professionalCents")).isEqualTo(1820L);
        assertThat(Json.path(history, 0, "houseCents")).isEqualTo(2730L);
        assertThat(Json.path(history, 0, "current")).isEqualTo(true);

        Object report = report(ownerA, day, null);
        assertThat(Json.path(report, "totalReceivedCents")).isEqualTo(4550L);
        assertThat(Json.path(report, "totalProfessionalCents")).isEqualTo(1820L);
        assertThat(Json.path(report, "totalHouseCents")).isEqualTo(2730L);
        assertThat(Json.path(report, "paidCount")).isEqualTo(1L);
        assertThat(Json.path(report, "averageTicketCents")).isEqualTo(4550L);
        assertThat(Json.path(report, "byMethod", 0, "paymentMethod")).isEqualTo("PIX");
    }

    @Test
    void mudarPercentualNaoAlteraAtendimentosAntigos() throws Exception {
        LocalDate day = window();
        Staff pro = professional(ownerA, "40");
        String before = appointment(tenantA, pro.id(), customer(tenantA), serviceA, day, "CONFIRMED", 10000);
        String after = appointment(tenantA, pro.id(), customer(tenantA), serviceA, day.plusDays(1), "CONFIRMED", 10000);
        pay(before, ownerA, 10000, "CASH");

        api.json(200, "PUT", "/api/professionals/" + pro.id() + "/commission", ownerA, "{\"commissionPercent\":55.5}");
        pay(after, ownerA, 10000, "CASH");

        Object old = api.json(200, "GET", "/api/appointments/" + before + "/payments", ownerA, null);
        assertThat(num(old, 0, "commissionPercent")).isEqualTo(40.0);
        assertThat(Json.path(old, 0, "professionalCents")).isEqualTo(4000L);
        Object recent = api.json(200, "GET", "/api/appointments/" + after + "/payments", ownerA, null);
        assertThat(num(recent, 0, "commissionPercent")).isEqualTo(55.5);
        assertThat(Json.path(recent, 0, "professionalCents")).isEqualTo(5550L);

        Object report = report(ownerA, day, pro.id());
        assertThat(Json.path(report, "totalProfessionalCents")).isEqualTo(9550L);
        assertThat(Json.path(report, "totalHouseCents")).isEqualTo(10450L);
    }

    @Test
    void arredondamentoNaoPerdeCentavoNoBanco() throws Exception {
        LocalDate day = window();
        Staff pro = professional(ownerA, "33.33");
        int[] values = {1, 2, 999, 3333, 10001};
        long total = 0;
        for (int i = 0; i < values.length; i++) {
            pay(appointment(tenantA, pro.id(), customer(tenantA), serviceA, day.plusDays(i), "CONFIRMED", 5000),
                    ownerA, values[i], "DEBIT_CARD");
            total += values[i];
        }

        Object report = report(ownerA, day, pro.id());
        long professional = (Long) Json.path(report, "totalProfessionalCents");
        long house = (Long) Json.path(report, "totalHouseCents");
        assertThat(Json.path(report, "totalReceivedCents")).isEqualTo(total);
        assertThat(professional + house).isEqualTo(total);
        assertThat(professional).isEqualTo(0 + 1 + 333 + 1111 + 3333);
    }

    @Test
    void donoQueTambemAtendeSegueAMesmaRegra() throws Exception {
        LocalDate day = window();
        Object own = api.json(201, "POST", "/api/professionals/me", ownerA, "{}");
        String ownerProfessional = (String) Json.path(own, "id");
        api.json(200, "PUT", "/api/professionals/" + ownerProfessional + "/commission", ownerA, "{\"commissionPercent\":70}");
        String appointment = appointment(tenantA, ownerProfessional, customer(tenantA), serviceA, day, "CONFIRMED", 5000);

        pay(appointment, ownerA, 5000, "CREDIT_CARD");

        Object report = report(ownerA, day, ownerProfessional);
        assertThat(Json.path(report, "totalProfessionalCents")).isEqualTo(3500L);
        assertThat(Json.path(report, "totalHouseCents")).isEqualTo(1500L);
    }

    @Test
    void faltaCanceladoFuturoEPendenteNaoEntramNoFinanceiro() throws Exception {
        LocalDate day = window();
        Staff pro = professional(ownerA, "40");
        String noShow = appointment(tenantA, pro.id(), customer(tenantA), serviceA, day, "CONFIRMED", 5000);
        String absent = appointment(tenantA, pro.id(), customer(tenantA), serviceA, day.plusDays(1), "CONFIRMED", 5000);
        String cancelled = appointment(tenantA, pro.id(), customer(tenantA), serviceA, day.plusDays(2), "CANCELLED", 5000);
        String pending = appointment(tenantA, pro.id(), customer(tenantA), serviceA, day.plusDays(3), "CONFIRMED", 5000);
        LocalDate future = LocalDate.now(ZoneOffset.UTC).plusDays(5);
        String upcoming = appointment(tenantA, pro.id(), customer(tenantA), serviceA, future, "CONFIRMED", 5000);

        api.json(200, "POST", "/api/appointments/" + noShow + "/no-show", pro.token(), null);
        Object absentView = api.json(200, "POST", "/api/appointments/" + absent + "/complete", pro.token(), "{\"attended\":false}");
        assertThat(Json.path(absentView, "status")).isEqualTo("NO_SHOW");
        assertThat(Json.path(absentView, "paymentStatus")).isNull();
        // contrato antigo, sem corpo: conclui, mas não inventa pagamento
        Object pendingView = api.json(200, "POST", "/api/appointments/" + pending + "/complete", pro.token(), null);
        assertThat(Json.path(pendingView, "paymentStatus")).isEqualTo("PENDING");
        assertThat(Json.path(pendingView, "paidCents")).isNull();

        assertError(400, "Falta não tem pagamento", "POST", "/api/appointments/" + upcoming + "/complete", pro.token(),
                "{\"attended\":false,\"paidCents\":100,\"paymentMethod\":\"PIX\"}");
        assertError(400, "ainda não começou", "POST", "/api/appointments/" + upcoming + "/complete", pro.token(),
                "{\"paidCents\":5000,\"paymentMethod\":\"PIX\"}");
        for (String id : List.of(noShow, cancelled, upcoming)) {
            assertError(409, "Só atendimentos concluídos", "PUT", "/api/appointments/" + id + "/payment", ownerA,
                    "{\"paidCents\":5000,\"paymentMethod\":\"PIX\"}");
        }

        Object report = api.json(200, "GET", "/api/finance/report?from=" + day + "&to=" + day.plusDays(300)
                + "&professionalId=" + pro.id(), ownerA, null);
        assertThat(Json.path(report, "paidCount")).isEqualTo(0L);
        assertThat(Json.path(report, "totalReceivedCents")).isEqualTo(0L);
        assertThat(Json.path(report, "averageTicketCents")).isEqualTo(0L);
        assertThat(api.sql("SELECT count(*) FROM appointment_payments WHERE professional_id = '" + pro.id() + "'"))
                .isEqualTo("0");
    }

    @Test
    void validaEntradaDoPagamentoComMensagemAmigavel() throws Exception {
        Staff pro = professional(ownerA, "40");
        String appointment = appointment(tenantA, pro.id(), customer(tenantA), serviceA, window(), "CONFIRMED", 5000);
        String path = "/api/appointments/" + appointment + "/complete";

        assertError(400, "não pode ser negativo", "POST", path, ownerA, "{\"paidCents\":-1,\"paymentMethod\":\"PIX\"}");
        assertError(400, "centavos inteiros", "POST", path, ownerA, "{\"paidCents\":45.5,\"paymentMethod\":\"PIX\"}");
        assertError(400, "Forma de pagamento inválida", "POST", path, ownerA, "{\"paidCents\":4500,\"paymentMethod\":\"BOLETO\"}");
        assertError(400, "Forma de pagamento inválida", "POST", path, ownerA, "{\"paidCents\":4500}");
        assertError(400, "Informe o valor pago", "POST", path, ownerA, "{\"paymentMethod\":\"PIX\"}");
        assertError(400, "acima do limite", "POST", path, ownerA, "{\"paidCents\":10000001,\"paymentMethod\":\"PIX\"}");

        // Nenhuma tentativa inválida concluiu o agendamento pela metade.
        assertThat(api.sql("SELECT status FROM appointments WHERE id = '" + appointment + "'")).isEqualTo("CONFIRMED");
        // Cortesia: valor zero é pagamento confirmado válido.
        Object free = api.json(200, "POST", path, ownerA, "{\"paidCents\":0,\"paymentMethod\":\"OTHER\"}");
        assertThat(Json.path(free, "paymentStatus")).isEqualTo("PAID");
    }

    @Test
    void conclusaoAutomaticaFicaPendenteAteAEquipeConfirmar() throws Exception {
        LocalDate day = window();
        Staff pro = professional(ownerA, "40");
        String customer = customer(tenantA);
        String forgotten = appointment(tenantA, pro.id(), customer, serviceA, day, "CONFIRMED", 5000);
        String neverCame = appointment(tenantA, pro.id(), customer, serviceA, day.plusDays(1), "CONFIRMED", 5000);

        api.app.getBean(TenantRunner.class).runAs(UUID.fromString(tenantA),
                () -> api.app.getBean(AppointmentService.class).autoComplete());

        Object history = api.json(200, "GET", "/api/customers/" + customer + "/appointments", ownerA, null);
        assertThat((List<?>) history).hasSize(2).allSatisfy(item -> {
            assertThat(Json.path(item, "status")).isEqualTo("COMPLETED");
            assertThat(Json.path(item, "paymentStatus")).isEqualTo("PENDING");
            assertThat(Json.path(item, "paidCents")).isNull();
        });
        assertThat(Json.path(report(ownerA, day, pro.id()), "paidCount")).isEqualTo(0L);

        // Depois a equipe resolve: um veio e pagou, o outro era falta.
        Object paid = api.json(200, "PUT", "/api/appointments/" + forgotten + "/payment", pro.token(),
                "{\"paidCents\":5000,\"paymentMethod\":\"CASH\"}");
        assertThat(Json.path(paid, "paymentStatus")).isEqualTo("PAID");
        Object missed = api.json(200, "POST", "/api/appointments/" + neverCame + "/no-show", pro.token(), null);
        assertThat(Json.path(missed, "status")).isEqualTo("NO_SHOW");
        assertError(409, "já tem pagamento confirmado", "POST", "/api/appointments/" + forgotten + "/no-show", ownerA, null);

        assertThat(Json.path(report(ownerA, day, pro.id()), "totalReceivedCents")).isEqualTo(5000L);
    }

    @Test
    void correcaoAtualizaRelatorioEMantemAuditoria() throws Exception {
        LocalDate day = window();
        Staff pro = professional(ownerA, "40");
        String appointment = appointment(tenantA, pro.id(), customer(tenantA), serviceA, day, "CONFIRMED", 5000);
        api.json(200, "POST", "/api/appointments/" + appointment + "/complete", pro.token(),
                "{\"paidCents\":5000,\"paymentMethod\":\"CASH\"}");
        // O percentual muda entre o pagamento e a correção: a correção mantém o da época.
        api.json(200, "PUT", "/api/professionals/" + pro.id() + "/commission", ownerA, "{\"commissionPercent\":90}");

        assertError(403, "Só o dono ou o gerente", "PUT", "/api/appointments/" + appointment + "/payment", pro.token(),
                "{\"paidCents\":1,\"paymentMethod\":\"CASH\"}");
        Object corrected = api.json(200, "PUT", "/api/appointments/" + appointment + "/payment", ownerA,
                "{\"paidCents\":4000,\"paymentMethod\":\"PIX\"}");
        assertThat(Json.path(corrected, "paidCents")).isEqualTo(4000L);

        Object report = report(ownerA, day, pro.id());
        assertThat(Json.path(report, "totalReceivedCents")).isEqualTo(4000L);
        assertThat(Json.path(report, "totalProfessionalCents")).isEqualTo(1600L);
        assertThat(Json.path(report, "paidCount")).isEqualTo(1L);

        Object history = api.json(200, "GET", "/api/appointments/" + appointment + "/payments", ownerA, null);
        assertThat((List<?>) history).hasSize(2);
        assertThat(Json.path(history, 0, "current")).isEqualTo(true);
        assertThat(Json.path(history, 0, "paidCents")).isEqualTo(4000L);
        assertThat(Json.path(history, 0, "paymentMethod")).isEqualTo("PIX");
        assertThat(Json.path(history, 0, "recordedByName")).isEqualTo("Dona A");
        assertThat(Json.path(history, 1, "current")).isEqualTo(false);
        assertThat(Json.path(history, 1, "paidCents")).isEqualTo(5000L);
        assertThat(Json.path(history, 1, "paymentMethod")).isEqualTo("CASH");
        assertThat(Json.path(history, 1, "supersededAt")).isNotNull();
        assertThat(Json.path(history, 1, "recordedByName")).isNotEqualTo("Dona A");

        // O banco recusa apagar ou reescrever o histórico, mesmo para o dono das tabelas.
        String where = " WHERE appointment_id = '" + appointment + "'";
        assertThatThrownBy(() -> api.sql("DELETE FROM appointment_payments" + where))
                .hasMessageContaining("não podem ser apagados");
        assertThatThrownBy(() -> api.sql("UPDATE appointment_payments SET paid_cents = 1, house_cents = 1, professional_cents = 0" + where))
                .hasMessageContaining("não podem ser alterados");
        assertThat(api.sql("SELECT count(*) FROM appointment_payments" + where)).isEqualTo("2");
    }

    // ------------------------------------------------------------------ permissões

    @Test
    void profissionalSoVeOProprioFinanceiro() throws Exception {
        LocalDate day = window();
        Staff ana = professional(ownerA, "40");
        Staff bia = professional(ownerA, "50");
        String ofAna = appointment(tenantA, ana.id(), customer(tenantA), serviceA, day, "CONFIRMED", 5000);
        String ofBia = appointment(tenantA, bia.id(), customer(tenantA), serviceA, day, "CONFIRMED", 8000);
        pay(ofAna, ownerA, 5000, "PIX");
        pay(ofBia, ownerA, 8000, "PIX");

        Object own = report(ana.token(), day, null);
        assertThat(Json.path(own, "totalReceivedCents")).isEqualTo(5000L);
        assertThat(Json.path(own, "professionalId")).isEqualTo(ana.id());
        assertThat((List<?>) Json.path(own, "byProfessional")).hasSize(1);
        assertThat(Json.path(own, "byProfessional", 0, "professionalId")).isEqualTo(ana.id());
        assertThat(report(ana.token(), day, ana.id())).isEqualTo(own);

        assertError(403, "seu próprio financeiro", "GET",
                "/api/finance/report?from=" + day + "&to=" + day + "&professionalId=" + bia.id(), ana.token(), null);
        assertError(403, "não é seu", "GET", "/api/appointments/" + ofBia + "/payments", ana.token(), null);
        assertError(403, "não é seu", "PUT", "/api/appointments/" + ofBia + "/payment", ana.token(),
                "{\"paidCents\":1,\"paymentMethod\":\"PIX\"}");

        Object all = report(ownerA, day, null);
        assertThat(Json.path(all, "totalReceivedCents")).isEqualTo(13000L);
        assertThat(Json.path(all, "totalProfessionalCents")).isEqualTo(2000L + 4000L);
        assertThat(Json.path(all, "averageTicketCents")).isEqualTo(6500L);
        assertThat((List<?>) Json.path(all, "byProfessional")).hasSize(2);
        assertThat(Json.path(report(ownerA, day, bia.id()), "totalReceivedCents")).isEqualTo(8000L);
        assertThat(api.send("GET", "/api/finance/report?from=" + day + "&to=" + day, null, null).statusCode()).isEqualTo(401);
    }

    @Test
    void soODonoConfiguraComissaoEDentroDaFaixa() throws Exception {
        Staff pro = professional(ownerA, "40");
        String path = "/api/professionals/" + pro.id() + "/commission";

        assertError(403, "Sem permissão", "PUT", path, pro.token(), "{\"commissionPercent\":100}");
        assertError(400, "entre 0 e 100", "PUT", path, ownerA, "{\"commissionPercent\":100.01}");
        assertError(400, "entre 0 e 100", "PUT", path, ownerA, "{\"commissionPercent\":-1}");
        assertError(400, "2 casas decimais", "PUT", path, ownerA, "{\"commissionPercent\":33.333}");
        assertError(400, "Informe o percentual", "PUT", path, ownerA, "{}");

        assertThat(num(api.json(200, "GET", "/api/professionals/" + pro.id(), ownerA, null), "commissionPercent")).isEqualTo(40.0);
        // O banco também barra, caso alguém escreva por fora da API.
        assertThatThrownBy(() -> api.sql("UPDATE professionals SET commission_percent = 101 WHERE id = '" + pro.id() + "'"))
                .hasMessageContaining("professionals_commission_percent_check");
    }

    // ------------------------------------------------------------------ ficha do cliente

    @Test
    void fichaDoClienteSomaSoGastoConfirmado() throws Exception {
        LocalDate day = window();
        Staff pro = professional(ownerA, "40");
        String customer = customer(tenantA);
        String first = appointment(tenantA, pro.id(), customer, serviceA, day, "CONFIRMED", 5000);
        String second = appointment(tenantA, pro.id(), customer, serviceA, day.plusDays(1), "CONFIRMED", 5000);
        String pending = appointment(tenantA, pro.id(), customer, serviceA2, day.plusDays(2), "CONFIRMED", 3000);
        String noShow = appointment(tenantA, pro.id(), customer, serviceA, day.plusDays(3), "CONFIRMED", 5000);
        appointment(tenantA, pro.id(), customer, serviceA, day.plusDays(4), "CANCELLED", 5000);
        pay(first, ownerA, 3000, "CASH");
        pay(second, ownerA, 5001, "PIX");
        api.json(200, "POST", "/api/appointments/" + pending + "/complete", ownerA, null);
        api.json(200, "POST", "/api/appointments/" + noShow + "/no-show", ownerA, null);
        // Uma correção não pode contar em dobro no gasto do cliente.
        api.json(200, "PUT", "/api/appointments/" + first + "/payment", ownerA, "{\"paidCents\":3500,\"paymentMethod\":\"CASH\"}");

        Object summary = api.json(200, "GET", "/api/customers/" + customer + "/summary", ownerA, null);
        assertThat(Json.path(summary, "completedVisits")).isEqualTo(3L);
        assertThat(Json.path(summary, "paidVisits")).isEqualTo(2L);
        assertThat(Json.path(summary, "pendingConfirmationVisits")).isEqualTo(1L);
        assertThat(Json.path(summary, "noShows")).isEqualTo(1L);
        assertThat(Json.path(summary, "totalSpentCents")).isEqualTo(8501L);
        assertThat(Json.path(summary, "averageTicketCents")).isEqualTo(4251L); // 4250,5 arredonda para cima
        assertThat((String) Json.path(summary, "lastVisitAt")).startsWith(day.plusDays(2).toString());
        assertThat(Json.path(summary, "topServices", 0, "serviceName")).isEqualTo("Corte");
        assertThat(Json.path(summary, "topServices", 0, "count")).isEqualTo(2L);
        assertThat(Json.path(summary, "topServices", 1, "serviceName")).isEqualTo("Barba");

        Object history = api.json(200, "GET", "/api/customers/" + customer + "/appointments", ownerA, null);
        assertThat((List<?>) history).hasSize(5);
        assertThat(Json.path(history, 0, "status")).isEqualTo("CANCELLED");
        assertThat(Json.path(history, 1, "status")).isEqualTo("NO_SHOW");
        assertThat(Json.path(history, 2, "paymentStatus")).isEqualTo("PENDING");
        assertThat(Json.path(history, 2, "serviceName")).isEqualTo("Barba");
        assertThat(Json.path(history, 3, "paidCents")).isEqualTo(5001L);
        assertThat(Json.path(history, 4, "paidCents")).isEqualTo(3500L);
        assertThat(Json.path(history, 4, "professionalName")).isNotNull();
        assertThat((List<?>) api.json(200, "GET", "/api/customers/" + customer + "/appointments?page=1&size=2", ownerA, null))
                .hasSize(2);

        Object empty = api.json(200, "GET", "/api/customers/" + customer(tenantA) + "/summary", ownerA, null);
        assertThat(Json.path(empty, "totalSpentCents")).isEqualTo(0L);
        assertThat(Json.path(empty, "averageTicketCents")).isEqualTo(0L);
        assertThat(Json.path(empty, "lastVisitAt")).isNull();
    }

    @Test
    void profissionalVeNaFichaSoOsAtendimentosDele() throws Exception {
        LocalDate day = window();
        Staff ana = professional(ownerA, "40");
        Staff bia = professional(ownerA, "50");
        String shared = customer(tenantA);
        String onlyBia = customer(tenantA);
        pay(appointment(tenantA, ana.id(), shared, serviceA, day, "CONFIRMED", 5000), ownerA, 5000, "PIX");
        pay(appointment(tenantA, bia.id(), shared, serviceA, day.plusDays(1), "CONFIRMED", 9000), ownerA, 9000, "PIX");
        pay(appointment(tenantA, bia.id(), onlyBia, serviceA, day.plusDays(2), "CONFIRMED", 9000), ownerA, 9000, "PIX");

        Object mine = api.json(200, "GET", "/api/customers/" + shared + "/summary", ana.token(), null);
        assertThat(Json.path(mine, "totalSpentCents")).isEqualTo(5000L);
        assertThat(Json.path(mine, "completedVisits")).isEqualTo(1L);
        assertThat((List<?>) api.json(200, "GET", "/api/customers/" + shared + "/appointments", ana.token(), null)).hasSize(1);
        assertThat(Json.path(api.json(200, "GET", "/api/customers/" + shared + "/summary", ownerA, null), "totalSpentCents"))
                .isEqualTo(14000L);

        assertError(403, "não é seu", "GET", "/api/customers/" + onlyBia + "/summary", ana.token(), null);
        assertError(403, "não é seu", "GET", "/api/customers/" + onlyBia + "/appointments", ana.token(), null);
    }

    // ------------------------------------------------------------------ multi-tenant

    @Test
    void outroEstabelecimentoNaoEnxergaFinanceiroNemFicha() throws Exception {
        LocalDate day = window();
        Staff proA = professional(ownerA, "40");
        String customerA = customer(tenantA);
        String appointmentA = appointment(tenantA, proA.id(), customerA, serviceA, day, "CONFIRMED", 5000);
        pay(appointmentA, ownerA, 5000, "PIX");
        Staff proB = professional(ownerB, "10");
        String serviceB = service(ownerB, "Corte B");
        String customerB = customer(tenantB);
        pay(appointment(tenantB, proB.id(), customerB, serviceB, day, "CONFIRMED", 700), ownerB, 700, "CASH");

        Object reportB = report(ownerB, day, null);
        assertThat(Json.path(reportB, "totalReceivedCents")).isEqualTo(700L);
        assertThat((List<?>) Json.path(reportB, "byProfessional")).hasSize(1);
        assertThat(Json.path(report(ownerB, day, proA.id()), "paidCount")).isEqualTo(0L);
        assertThat(Json.path(report(ownerA, day, proA.id()), "totalReceivedCents")).isEqualTo(5000L);

        assertError(404, "Cliente não encontrado", "GET", "/api/customers/" + customerA + "/summary", ownerB, null);
        assertError(404, "Cliente não encontrado", "GET", "/api/customers/" + customerA + "/appointments", ownerB, null);
        assertError(404, "Agendamento não encontrado", "GET", "/api/appointments/" + appointmentA + "/payments", ownerB, null);
        assertError(404, "Agendamento não encontrado", "PUT", "/api/appointments/" + appointmentA + "/payment", ownerB,
                "{\"paidCents\":1,\"paymentMethod\":\"PIX\"}");
        assertError(404, "Profissional não encontrado", "PUT", "/api/professionals/" + proA.id() + "/commission", ownerB,
                "{\"commissionPercent\":1}");

        // RLS direto no banco, como o usuário da aplicação: sem tenant não vê nada; com B, só o de B.
        String count = "SELECT count(*) FROM appointment_payments";
        assertThat(api.sqlAsApp("", count)).isEqualTo("0");
        assertThat(api.sqlAsApp(tenantB, count + " WHERE tenant_id = '" + tenantA + "'")).isEqualTo("0");
        assertThat(api.sqlAsApp(tenantB, count)).isEqualTo("1");
    }

    // ------------------------------------------------------------------ pagamentos pendentes

    @Test
    void pendentesDoMaisAntigoAoMaisRecenteComTotais() throws Exception {
        LocalDate day = window();
        Staff pro = professional(ownerA, "40");
        String customer = customer(tenantA);
        // criados fora de ordem de propósito
        String recent = appointment(tenantA, pro.id(), customer, serviceA2, day.plusDays(5), "COMPLETED", 3000);
        String old = appointment(tenantA, pro.id(), customer, serviceA, day, "COMPLETED", 5000);
        pay(appointment(tenantA, pro.id(), customer, serviceA, day.plusDays(1), "CONFIRMED", 7000), ownerA, 7000, "PIX");
        appointment(tenantA, pro.id(), customer, serviceA, day.plusDays(2), "NO_SHOW", 7000);
        appointment(tenantA, pro.id(), customer, serviceA, day.plusDays(3), "CANCELLED", 7000);
        appointment(tenantA, pro.id(), customer, serviceA, LocalDate.now(ZoneOffset.UTC).plusDays(5), "CONFIRMED", 7000);

        Object all = pending(ownerA, "?professionalId=" + pro.id());
        assertThat((List<?>) Json.path(all, "items")).hasSize(2);
        assertThat(Json.path(all, "totalCount")).isEqualTo(2L);
        assertThat(Json.path(all, "totalPriceCents")).isEqualTo(8000L);
        assertThat(Json.path(all, "items", 0, "appointmentId")).isEqualTo(old);
        assertThat(Json.path(all, "items", 1, "appointmentId")).isEqualTo(recent);
        assertThat((String) Json.path(all, "items", 0, "startAt")).startsWith(day + "T15:00");
        assertThat(Json.path(all, "items", 0, "customerId")).isEqualTo(customer);
        assertThat((String) Json.path(all, "items", 0, "customerName")).startsWith("Cliente ");
        assertThat((String) Json.path(all, "items", 0, "customerPhone")).startsWith("+55119");
        assertThat(Json.path(all, "items", 0, "serviceName")).isEqualTo("Corte");
        assertThat(Json.path(all, "items", 0, "professionalId")).isEqualTo(pro.id());
        assertThat((String) Json.path(all, "items", 0, "professionalName")).startsWith("Pro ");
        assertThat(Json.path(all, "items", 0, "priceCents")).isEqualTo(5000L);
        assertThat(Json.path(all, "items", 0, "daysPending")).isEqualTo(
                Duration.between(day.atTime(15, 0).toInstant(ZoneOffset.UTC), Instant.now()).toDays());

        Object second = pending(ownerA, "?professionalId=" + pro.id() + "&page=1&size=1");
        assertThat((List<?>) Json.path(second, "items")).hasSize(1);
        assertThat(Json.path(second, "items", 0, "appointmentId")).isEqualTo(recent);
        assertThat(Json.path(second, "totalCount")).isEqualTo(2L);
        assertThat(Json.path(second, "totalPriceCents")).isEqualTo(8000L);
        assertThat(Json.path(pending(ownerA, "?size=1000"), "size")).isEqualTo(100L);

        // pendente não é receita; confirmado o pagamento, sai da lista
        assertThat(Json.path(report(ownerA, day, pro.id()), "totalReceivedCents")).isEqualTo(7000L);
        api.json(200, "PUT", "/api/appointments/" + old + "/payment", ownerA, "{\"paidCents\":5000,\"paymentMethod\":\"PIX\"}");
        assertThat(Json.path(pending(ownerA, "?professionalId=" + pro.id()), "totalPriceCents")).isEqualTo(3000L);
    }

    @Test
    void pendentesRespeitamPapelEEstabelecimento() throws Exception {
        LocalDate day = window();
        Staff ana = professional(ownerA, "40");
        Staff bia = professional(ownerA, "50");
        String ofAna = appointment(tenantA, ana.id(), customer(tenantA), serviceA, day, "COMPLETED", 5000);
        String ofBia = appointment(tenantA, bia.id(), customer(tenantA), serviceA, day, "COMPLETED", 8000);

        Object own = pending(ana.token(), "");
        assertThat((List<?>) Json.path(own, "items")).hasSize(1);
        assertThat(Json.path(own, "items", 0, "appointmentId")).isEqualTo(ofAna);
        assertThat(Json.path(own, "totalCount")).isEqualTo(1L);
        assertThat(Json.path(own, "totalPriceCents")).isEqualTo(5000L);
        assertError(403, "seu próprio financeiro", "GET", "/api/finance/pending-payments?professionalId=" + bia.id(),
                ana.token(), null);

        // sem filtro, o dono vê o estabelecimento inteiro
        Object all = pending(ownerA, "?size=100");
        assertThat(api.send("GET", "/api/finance/pending-payments?size=100", ownerA, null).body()).contains(ofAna, ofBia);
        assertThat(String.valueOf(Json.path(all, "totalCount"))).isEqualTo(api.sql(
                "SELECT count(*) FROM appointments a WHERE a.tenant_id = '" + tenantA + "' AND a.status = 'COMPLETED' "
                        + "AND NOT EXISTS (SELECT 1 FROM appointment_payments p WHERE p.appointment_id = a.id "
                        + "AND p.superseded_at IS NULL)"));

        assertThat(api.send("GET", "/api/finance/pending-payments?size=100", ownerB, null).body()).doesNotContain(ofAna, ofBia);
        assertThat(Json.path(pending(ownerB, "?professionalId=" + ana.id()), "totalCount")).isEqualTo(0L);
        assertThat(api.send("GET", "/api/finance/pending-payments", null, null).statusCode()).isEqualTo(401);
        assertError(400, "Requisição inválida", "GET", "/api/finance/pending-payments?professionalId=abc", ownerA, null);
    }

    // ------------------------------------------------------------------ apoio

    /** Janela de 10 dias no passado, exclusiva de cada teste. */
    private static LocalDate window() {
        return LocalDate.now(ZoneOffset.UTC).minusDays(3000 - 20L * WINDOWS.incrementAndGet());
    }

    private static Object report(String token, LocalDate day, String professionalId) throws Exception {
        return api.json(200, "GET", "/api/finance/report?from=" + day + "&to=" + day.plusDays(9)
                + (professionalId == null ? "" : "&professionalId=" + professionalId), token, null);
    }

    private static Object pending(String token, String query) throws Exception {
        return api.json(200, "GET", "/api/finance/pending-payments" + query, token, null);
    }

    private static void pay(String appointment, String token, int cents, String method) throws Exception {
        api.json(200, "POST", "/api/appointments/" + appointment + "/complete", token,
                "{\"paidCents\":" + cents + ",\"paymentMethod\":\"" + method + "\"}");
    }

    private static String service(String owner, String name) throws Exception {
        return (String) Json.path(api.json(201, "POST", "/api/catalog/services", owner, "{\"name\":\"" + name + "\"}"), "id");
    }

    private static Staff professional(String owner, String percent) throws Exception {
        String email = "pro" + SEQ.incrementAndGet() + "@equipe.test";
        Object created = api.json(201, "POST", "/api/professionals", owner,
                "{\"displayName\":\"Pro " + email + "\",\"email\":\"" + email + "\",\"password\":\"senha-segura-1\"}");
        String id = (String) Json.path(created, "id");
        api.json(200, "PUT", "/api/professionals/" + id + "/commission", owner, "{\"commissionPercent\":" + percent + "}");
        api.internalAgenda(owner, id);
        // Token emitido direto: o login tem limite por IP e a suíte cria muitos profissionais.
        String token = api.app.getBean(JwtService.class).issue(new AuthPrincipal(
                UUID.fromString((String) Json.path(created, "userId")),
                UUID.fromString(owner.equals(ownerA) ? tenantA : tenantB), Role.PROFESSIONAL), Duration.ofHours(1));
        return new Staff(id, token);
    }

    private static String customer(String tenant) throws Exception {
        int n = SEQ.incrementAndGet();
        return api.sql("INSERT INTO customers(tenant_id, name, phone) VALUES ('" + tenant + "', 'Cliente " + n
                + "', '+55119" + String.format("%08d", n) + "') RETURNING id");
    }

    /** Agendamento de 30 min às 15h UTC (meio-dia em São Paulo) do dia informado. */
    private static String appointment(String tenant, String professional, String customer, String service,
                                      LocalDate day, String status, int priceCents) throws Exception {
        return api.sql("INSERT INTO appointments(tenant_id, customer_id, professional_id, service_id, start_at, end_at, "
                + "status, source, duration_min, price_cents" + ("CANCELLED".equals(status) ? ", cancelled_at" : "") + ") VALUES ('"
                + tenant + "','" + customer + "','" + professional + "','" + service + "','" + day + " 15:00Z','" + day
                + " 15:30Z','" + status + "','PANEL',30," + priceCents + ("CANCELLED".equals(status) ? ", now()" : "") + ") RETURNING id");
    }

    private static double num(Object root, Object... path) {
        return ((Number) Json.path(root, path)).doubleValue();
    }

    private static void assertError(int status, String messagePart, String method, String path, String token,
                                    String json) throws Exception {
        var response = api.send(method, path, token, json);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.body()).startsWith("{\"error\":\"").contains(messagePart);
    }
}
