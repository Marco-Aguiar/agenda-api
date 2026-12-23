package com.agenda_api;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifica isolamento real entre tenants via RLS.
 * Usa duas conexões: `su` (superusuário, bypassa RLS) para setup,
 * e `app` (agenda_app, sujeito ao RLS) para os testes de isolamento.
 */
class TenantIsolationTest {

    static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:17-alpine");

    static Connection su;   // superusuário — bypassa RLS, usado só no setup
    static Connection app;  // agenda_app — sujeito ao RLS

    static String tenantA, tenantB;
    static String userA, userB;
    static String professionalA, professionalB;
    static String serviceA, serviceB;
    static String customerA, customerB;
    static String appointmentA, appointmentB;

    @BeforeAll
    static void setUp() throws Exception {
        PG.start();
        su = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());

        // agenda_app precisa existir ANTES do Flyway para o DO $$ IF EXISTS $$ grant funcionar
        exec(su, "CREATE ROLE agenda_app WITH LOGIN PASSWORD 'test'");

        Flyway.configure()
                .dataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())
                .placeholders(Map.of("apppassword", "test"))
                .load().migrate();

        app = DriverManager.getConnection(PG.getJdbcUrl(), "agenda_app", "test");

        // Cria dados para dois tenants usando superusuário (bypassa RLS)
        tenantA = one(su, "INSERT INTO tenants(slug, name) VALUES ('tenant-a', 'Tenant A') RETURNING id");
        tenantB = one(su, "INSERT INTO tenants(slug, name) VALUES ('tenant-b', 'Tenant B') RETURNING id");

        userA = one(su, "INSERT INTO users(tenant_id, role, name, email, password_hash) "
                + "VALUES ('" + tenantA + "', 'PROFESSIONAL', 'Prof A', 'profa@a.com', 'x') RETURNING id");
        userB = one(su, "INSERT INTO users(tenant_id, role, name, email, password_hash) "
                + "VALUES ('" + tenantB + "', 'PROFESSIONAL', 'Prof B', 'profb@b.com', 'x') RETURNING id");

        professionalA = one(su, "INSERT INTO professionals(tenant_id, user_id, display_name) "
                + "VALUES ('" + tenantA + "', '" + userA + "', 'Prof A') RETURNING id");
        professionalB = one(su, "INSERT INTO professionals(tenant_id, user_id, display_name) "
                + "VALUES ('" + tenantB + "', '" + userB + "', 'Prof B') RETURNING id");

        serviceA = one(su, "INSERT INTO services(tenant_id, name) VALUES ('" + tenantA + "', 'Corte A') RETURNING id");
        serviceB = one(su, "INSERT INTO services(tenant_id, name) VALUES ('" + tenantB + "', 'Corte B') RETURNING id");

        customerA = one(su, "INSERT INTO customers(tenant_id, name, email, phone) "
                + "VALUES ('" + tenantA + "', 'Cliente A', 'cli@a.com', '+5511999990001') RETURNING id");
        customerB = one(su, "INSERT INTO customers(tenant_id, name, email, phone) "
                + "VALUES ('" + tenantB + "', 'Cliente B', 'cli@b.com', '+5511999990002') RETURNING id");

        appointmentA = one(su, "INSERT INTO appointments(tenant_id, customer_id, professional_id, service_id, "
                + "start_at, end_at, status, source, duration_min, price_cents) VALUES ('"
                + tenantA + "','" + customerA + "','" + professionalA + "','" + serviceA
                + "','2027-03-01 10:00Z','2027-03-01 10:30Z','CONFIRMED','LINK',30,5000) RETURNING id");

        appointmentB = one(su, "INSERT INTO appointments(tenant_id, customer_id, professional_id, service_id, "
                + "start_at, end_at, status, source, duration_min, price_cents) VALUES ('"
                + tenantB + "','" + customerB + "','" + professionalB + "','" + serviceB
                + "','2027-03-01 10:00Z','2027-03-01 10:30Z','CONFIRMED','LINK',30,5000) RETURNING id");
    }

    @AfterAll
    static void tearDown() throws Exception {
        app.close();
        su.close();
        PG.stop();
    }

    // ------------------------------------------------------------------ testes

    @Test
    void contexto_vazio_nao_exibe_nenhum_dado() throws Exception {
        setTenant(app, "");
        assertCount(app, "SELECT count(*) FROM appointments", 0);
        assertCount(app, "SELECT count(*) FROM users", 0);
        assertCount(app, "SELECT count(*) FROM customers", 0);
        assertCount(app, "SELECT count(*) FROM professionals", 0);
    }

    @Test
    void tenant_a_ve_so_seus_proprios_appointments() throws Exception {
        setTenant(app, tenantA);
        assertCount(app, "SELECT count(*) FROM appointments", 1);
        assertCount(app, "SELECT count(*) FROM customers", 1);
        assertCount(app, "SELECT count(*) FROM professionals", 1);
    }

    @Test
    void tenant_a_nao_ve_appointment_de_tenant_b_por_id() throws Exception {
        setTenant(app, tenantA);
        assertCount(app, "SELECT count(*) FROM appointments WHERE id = '" + appointmentB + "'", 0);
    }

    @Test
    void tenant_b_nao_ve_appointment_de_tenant_a_por_id() throws Exception {
        setTenant(app, tenantB);
        assertCount(app, "SELECT count(*) FROM appointments WHERE id = '" + appointmentA + "'", 0);
    }

    @Test
    void tenant_a_nao_ve_usuarios_do_tenant_b() throws Exception {
        setTenant(app, tenantA);
        assertCount(app, "SELECT count(*) FROM users WHERE id = '" + userB + "'", 0);
        assertCount(app, "SELECT count(*) FROM professionals WHERE id = '" + professionalB + "'", 0);
    }

    @Test
    void insert_com_tenant_id_errado_e_rejeitado_pelo_rls() throws Exception {
        setTenant(app, tenantA);
        // Tenta inserir um customer carimbado com tenantB enquanto o contexto é tenantA
        assertThatThrownBy(() -> exec(app,
                "INSERT INTO customers(tenant_id, name, email, phone) VALUES ('"
                + tenantB + "', 'Invasor', 'inv@inv.com', '+5511999990099')"))
                .isInstanceOf(SQLException.class);
    }

    @Test
    void troca_de_contexto_atualiza_visibilidade_imediatamente() throws Exception {
        setTenant(app, tenantA);
        assertCount(app, "SELECT count(*) FROM appointments", 1);

        setTenant(app, tenantB);
        assertCount(app, "SELECT count(*) FROM appointments", 1);

        setTenant(app, "");
        assertCount(app, "SELECT count(*) FROM appointments", 0);
    }

    // ------------------------------------------------------------------ apoio

    static void setTenant(Connection conn, String tenantId) throws SQLException {
        try (var ps = conn.prepareStatement("SELECT set_config('app.tenant_id', ?, false)")) {
            ps.setString(1, tenantId);
            ps.execute();
        }
    }

    static void assertCount(Connection conn, String sql, long expected) throws SQLException {
        try (var st = conn.createStatement(); var rs = st.executeQuery(sql)) {
            rs.next();
            assertThat(rs.getLong(1)).isEqualTo(expected);
        }
    }

    static String one(Connection conn, String sql) throws SQLException {
        try (var st = conn.createStatement(); var rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    static void exec(Connection conn, String sql) throws SQLException {
        try (var st = conn.createStatement()) {
            st.execute(sql);
        }
    }
}
