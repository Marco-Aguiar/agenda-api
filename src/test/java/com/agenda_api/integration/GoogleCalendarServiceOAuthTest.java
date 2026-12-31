package com.agenda_api.integration;

import com.agenda_api.common.error.ApiException;
import com.agenda_api.professional.Professional;
import com.agenda_api.professional.ProfessionalRepository;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GoogleCalendarServiceOAuthTest {

    private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID PROFESSIONAL_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID USER_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    @Test
    void urlUsaStateOpacoVinculadoAoUsuario() {
        FakeStateStore store = new FakeStateStore();
        GoogleCalendarService service = service(store, professional(TENANT_ID, USER_ID));

        String url = service.buildAuthUrl(USER_ID, TENANT_ID, PROFESSIONAL_ID);

        assertTrue(url.contains("state=state-opaco"));
        assertFalse(url.contains(TENANT_ID.toString()));
        assertFalse(url.contains(PROFESSIONAL_ID.toString()));
        assertEquals(
                new GoogleOAuthStateStore.PendingConnection(TENANT_ID, PROFESSIONAL_ID, USER_ID),
                store.issued);
    }

    @Test
    void stateForjadoEhRejeitado() {
        GoogleCalendarService service = service(new FakeStateStore(), professional(TENANT_ID, USER_ID));

        ApiException exception = assertThrows(
                ApiException.class,
                () -> service.resolveCallback(TENANT_ID + ":" + PROFESSIONAL_ID));

        assertEquals(400, exception.status().value());
    }

    @Test
    void stateSoPodeSerConsumidoUmaVez() {
        FakeStateStore store = new FakeStateStore();
        GoogleCalendarService service = service(store, professional(TENANT_ID, USER_ID));
        service.buildAuthUrl(USER_ID, TENANT_ID, PROFESSIONAL_ID);

        GoogleOAuthStateStore.PendingConnection pending = service.resolveCallback("state-opaco");

        assertEquals(TENANT_ID, pending.tenantId());
        assertThrows(ApiException.class, () -> service.resolveCallback("state-opaco"));
    }

    @Test
    void callbackDeOutroUsuarioEhRejeitadoAntesDaTrocaDoToken() {
        UUID outroUsuario = UUID.fromString("44444444-4444-4444-4444-444444444444");
        GoogleCalendarService service = service(new FakeStateStore(), professional(TENANT_ID, USER_ID));
        GoogleOAuthStateStore.PendingConnection pending =
                new GoogleOAuthStateStore.PendingConnection(TENANT_ID, PROFESSIONAL_ID, outroUsuario);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> service.completeCallback("codigo-google", pending));

        assertEquals(403, exception.status().value());
    }

    @Test
    void callbackDeOutroTenantEhRejeitadoAntesDaTrocaDoToken() {
        UUID outroTenant = UUID.fromString("55555555-5555-5555-5555-555555555555");
        GoogleCalendarService service = service(new FakeStateStore(), professional(TENANT_ID, USER_ID));
        GoogleOAuthStateStore.PendingConnection pending =
                new GoogleOAuthStateStore.PendingConnection(outroTenant, PROFESSIONAL_ID, USER_ID);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> service.completeCallback("codigo-google", pending));

        assertEquals(403, exception.status().value());
    }

    private static GoogleCalendarService service(FakeStateStore store, Professional professional) {
        ProfessionalRepository professionals = proxy(ProfessionalRepository.class, (proxy, method, args) -> {
            if (method.getName().equals("findById")) {
                return Optional.of(professional);
            }
            return defaultValue(method.getReturnType());
        });

        IntegrationTokenRepository tokens = proxy(IntegrationTokenRepository.class,
                (proxy, method, args) -> defaultValue(method.getReturnType()));

        return new GoogleCalendarService(
                tokens,
                professionals,
                store,
                new com.agenda_api.professional.AgendaSourceService(null, tokens, java.time.Clock.systemUTC()),
                "client-id-de-teste",
                "client-secret-de-teste",
                "http://localhost:8080/api/integrations/google/callback");
    }

    private static Professional professional(UUID tenantId, UUID userId) {
        Professional professional = new Professional(tenantId, userId, "Profissional Teste");
        try {
            Field id = Professional.class.getDeclaredField("id");
            id.setAccessible(true);
            id.set(professional, PROFESSIONAL_ID);
            return professional;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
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

    private static final class FakeStateStore implements GoogleOAuthStateStore {
        private final Map<String, PendingConnection> states = new HashMap<>();
        private PendingConnection issued;

        @Override
        public String issue(PendingConnection pendingConnection) {
            issued = pendingConnection;
            states.put("state-opaco", pendingConnection);
            return "state-opaco";
        }

        @Override
        public Optional<PendingConnection> consume(String state) {
            return Optional.ofNullable(states.remove(state));
        }
    }
}
