package com.agenda_api;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Precisa de Docker rodando. Aplica as migrations num Postgres real e testa as regras do banco. */
class MigrationConstraintsTest {

    static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:17-alpine");
    static Connection c;
    static String tenant, user, professional, service, customer;

    @BeforeAll
    static void setUp() throws Exception {
        PG.start();
        Flyway.configure().dataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())
                .placeholders(java.util.Map.of("apppassword", "teste")).load().migrate();
        c = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());
        tenant = one("INSERT INTO tenants(slug, name) VALUES ('barbearia-teste', 'Barbearia Teste') RETURNING id");
        user = one("INSERT INTO users(tenant_id, role, name, email, password_hash) "
                + "VALUES ('" + tenant + "', 'PROFESSIONAL', 'Joao', 'joao@teste.com', 'x') RETURNING id");
        professional = one("INSERT INTO professionals(tenant_id, user_id, display_name) "
                + "VALUES ('" + tenant + "', '" + user + "', 'Joao') RETURNING id");
        service = one("INSERT INTO services(tenant_id, name) VALUES ('" + tenant + "', 'Corte') RETURNING id");
        customer = one("INSERT INTO customers(tenant_id, name, email, phone) "
                + "VALUES ('" + tenant + "', 'Cliente', 'cli@teste.com', '+5515999990000') RETURNING id");
    }

    @AfterAll
    static void tearDown() throws Exception {
        c.close();
        PG.stop();
    }

    static String one(String sql) throws SQLException {
        try (var st = c.createStatement(); var rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    static void exec(String sql) throws SQLException {
        try (var st = c.createStatement()) {
            st.execute(sql);
        }
    }

    static void appointment(String status, String start, String end) throws SQLException {
        String hold = status.equals("HOLD") ? "now() + interval '10 minutes'" : "NULL";
        exec("INSERT INTO appointments(tenant_id, customer_id, professional_id, service_id, start_at, end_at, "
                + "status, source, duration_min, price_cents, hold_expires_at) VALUES ('" + tenant + "', '" + customer
                + "', '" + professional + "', '" + service + "', '" + start + "', '" + end + "', '" + status
                + "', 'LINK', 30, 5000, " + hold + ")");
    }

    static void assertSqlState(String expected, ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(SQLException.class)
                .extracting(e -> ((SQLException) e).getSQLState()).isEqualTo(expected);
    }

    @Test
    void grade_do_profissional_comeca_em_30_minutos() throws Exception {
        assertThat(one("SELECT slot_step_min FROM professionals WHERE id = '" + professional + "'")).isEqualTo("30");
    }

    @Test
    void agendamentos_sobrepostos_do_mesmo_profissional_sao_rejeitados() throws Exception {
        appointment("CONFIRMED", "2027-02-02 10:00Z", "2027-02-02 10:30Z");
        assertSqlState("23P01", () -> appointment("CONFIRMED", "2027-02-02 10:15Z", "2027-02-02 10:45Z"));
    }

    @Test
    void agendamentos_adjacentes_e_cancelados_nao_conflitam() throws Exception {
        appointment("CONFIRMED", "2027-02-03 10:00Z", "2027-02-03 10:30Z");
        appointment("CONFIRMED", "2027-02-03 10:30Z", "2027-02-03 11:00Z");
        appointment("CANCELLED", "2027-02-03 10:00Z", "2027-02-03 10:30Z");
    }

    @Test
    void reserva_temporaria_ocupa_o_horario() throws Exception {
        appointment("CONFIRMED", "2027-02-04 10:00Z", "2027-02-04 10:30Z");
        assertSqlState("23P01", () -> appointment("HOLD", "2027-02-04 10:00Z", "2027-02-04 10:30Z"));
    }

    @Test
    void reserva_exige_hora_de_expiracao() {
        assertSqlState("23514", () -> exec("INSERT INTO appointments(tenant_id, customer_id, professional_id, "
                + "service_id, start_at, end_at, status, source, duration_min, price_cents) VALUES ('" + tenant + "', '"
                + customer + "', '" + professional + "', '" + service + "', '2027-02-05 10:00Z', '2027-02-05 10:30Z', "
                + "'HOLD', 'LINK', 30, 5000)"));
    }

    @Test
    void folga_com_agendamento_no_periodo_e_rejeitada() throws Exception {
        // 13:00Z = 10:00 em São Paulo
        appointment("CONFIRMED", "2027-02-10 13:00Z", "2027-02-10 13:30Z");
        assertThatThrownBy(() -> exec("INSERT INTO schedule_exceptions(tenant_id, professional_id, day, kind) "
                + "VALUES ('" + tenant + "', '" + professional + "', '2027-02-10', 'OFF')"))
                .hasMessageContaining("agendamentos");
    }

    @Test
    void folga_em_periodo_sem_agendamento_e_aceita() throws Exception {
        appointment("CONFIRMED", "2027-02-11 13:00Z", "2027-02-11 13:30Z");
        // folga das 14:00 às 18:00 locais; o agendamento é às 10:00 locais
        exec("INSERT INTO schedule_exceptions(tenant_id, professional_id, day, kind, start_min, end_min) VALUES ('"
                + tenant + "', '" + professional + "', '2027-02-11', 'OFF', 840, 1080)");
        exec("INSERT INTO schedule_exceptions(tenant_id, professional_id, day, kind) VALUES ('"
                + tenant + "', '" + professional + "', '2027-02-12', 'OFF')");
    }

    @Test
    void so_pode_haver_um_bloqueio_ativo_por_cliente() throws Exception {
        String insert = "INSERT INTO customer_blocks(tenant_id, customer_id, blocked_by) VALUES ('"
                + tenant + "', '" + customer + "', '" + user + "')";
        exec(insert);
        assertSqlState("23505", () -> exec(insert));
    }

    @Test
    void janelas_de_trabalho_sobrepostas_sao_rejeitadas() throws Exception {
        String base = "INSERT INTO work_windows(tenant_id, professional_id, weekday, start_min, end_min) VALUES ('"
                + tenant + "', '" + professional + "', 1, ";
        exec(base + "540, 720)");
        assertSqlState("23P01", () -> exec(base + "600, 780)"));
    }

    @Test
    void telefone_precisa_estar_em_formato_internacional() {
        assertSqlState("23514", () -> exec("INSERT INTO customers(tenant_id, name, email, phone) VALUES ('"
                + tenant + "', 'X', 'x@teste.com', '15999990000')"));
    }
}
