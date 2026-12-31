package com.agenda_api.integration;

import com.agenda_api.professional.ProfessionalRepository;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GoogleCalendarServiceTokenTest {

    @Test
    void persisteAccessTokenRenovadoSemPerderRefreshToken() {
        UUID tenantId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID professionalId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        IntegrationToken token = new IntegrationToken(
                tenantId,
                professionalId,
                "google_calendar",
                "access-antigo",
                "refresh-original",
                Instant.parse("2027-01-12T12:00:00Z"),
                "calendar.events");

        IntegrationTokenRepository tokens = proxy(IntegrationTokenRepository.class, (proxy, method, args) -> {
            if (method.getName().equals("findByProfessionalIdAndProvider")) {
                return Optional.of(token);
            }
            return defaultValue(method.getReturnType());
        });
        ProfessionalRepository professionals = proxy(ProfessionalRepository.class,
                (proxy, method, args) -> defaultValue(method.getReturnType()));
        GoogleOAuthStateStore stateStore = new GoogleOAuthStateStore() {
            @Override
            public String issue(PendingConnection pendingConnection) {
                return "state";
            }

            @Override
            public Optional<PendingConnection> consume(String state) {
                return Optional.empty();
            }
        };

        GoogleCalendarService service = new GoogleCalendarService(
                tokens,
                professionals,
                stateStore,
                new com.agenda_api.professional.AgendaSourceService(null, tokens, java.time.Clock.systemUTC()),
                "client-id-de-teste",
                "client-secret-de-teste",
                "http://localhost:8080/api/integrations/google/callback");

        Instant expiresAt = Instant.parse("2027-01-12T13:00:00Z");
        service.updateRefreshedToken(professionalId, "access-novo", null, expiresAt);

        assertEquals("access-novo", token.getAccessToken());
        assertEquals("refresh-original", token.getRefreshToken());
        assertEquals(expiresAt, token.getExpiresAt());
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, java.lang.reflect.InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler);
    }

    private static Object defaultValue(Class<?> type) {
        if (type == Optional.class) return Optional.empty();
        if (!type.isPrimitive()) return null;
        if (type == boolean.class) return false;
        if (type == char.class) return '\0';
        if (type == byte.class) return (byte) 0;
        if (type == short.class) return (short) 0;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0f;
        if (type == double.class) return 0d;
        return null;
    }
}
