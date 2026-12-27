package com.agenda_api.auth;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtServiceTest {

    static final String SECRET = "0123456789abcdef0123456789abcdef";
    static final Instant NOW = Instant.parse("2027-01-12T12:00:00Z");

    static JwtService service(String secret, Instant at) {
        return new JwtService(secret, Clock.fixed(at, ZoneOffset.UTC));
    }

    static final AuthPrincipal PRINCIPAL = new AuthPrincipal(
            UUID.fromString("11111111-1111-1111-1111-111111111111"),
            UUID.fromString("22222222-2222-2222-2222-222222222222"), Role.OWNER);

    @Test
    void tokenEmitidoEValidado() {
        String token = service(SECRET, NOW).issue(PRINCIPAL, Duration.ofHours(1));
        assertEquals(Optional.of(PRINCIPAL), service(SECRET, NOW.plusSeconds(60)).parse(token));
    }

    @Test
    void tokenExpiradoEhRejeitado() {
        String token = service(SECRET, NOW).issue(PRINCIPAL, Duration.ofHours(1));
        assertTrue(service(SECRET, NOW.plus(Duration.ofHours(1))).parse(token).isEmpty());
        assertTrue(service(SECRET, NOW.plus(Duration.ofHours(2))).parse(token).isEmpty());
    }

    @Test
    void assinaturaAdulteradaEhRejeitada() {
        String token = service(SECRET, NOW).issue(PRINCIPAL, Duration.ofHours(1));
        String[] parts = token.split("\\.");
        String forgedPayload = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"sub\":\"" + PRINCIPAL.subjectId() + "\",\"tid\":\"" + PRINCIPAL.tenantId()
                        + "\",\"role\":\"OWNER\",\"exp\":9999999999}").getBytes());
        assertTrue(service(SECRET, NOW).parse(parts[0] + "." + forgedPayload + "." + parts[2]).isEmpty());
        assertTrue(service(SECRET, NOW).parse(token.substring(0, token.length() - 2) + "xx").isEmpty());
    }

    @Test
    void segredoDiferenteEhRejeitado() {
        String token = service(SECRET, NOW).issue(PRINCIPAL, Duration.ofHours(1));
        assertTrue(service("ffffffffffffffffffffffffffffffff", NOW).parse(token).isEmpty());
    }

    @Test
    void lixoNaoQuebra() {
        JwtService jwt = service(SECRET, NOW);
        assertTrue(jwt.parse("").isEmpty());
        assertTrue(jwt.parse("a.b.c").isEmpty());
        assertTrue(jwt.parse("sem-pontos").isEmpty());
    }

    @Test
    void segredoPadraoDeDesenvolvimentoEhRecusado() {
        assertThrows(IllegalStateException.class,
                () -> service("dev-only-secret-change-me-in-production-please", NOW));
        assertThrows(IllegalStateException.class, () -> service("", NOW));
    }

    @Test
    void segredoCurtoEhRecusado() {
        assertThrows(IllegalStateException.class, () -> service("curto", NOW));
    }
}
