package com.agenda_api.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthFilterTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-12T12:00:00Z"), ZoneOffset.UTC);

    private final JwtService jwt = new JwtService(SECRET, CLOCK);
    private final AuthFilter filter = newFilter(Optional.empty());

    @Test
    void liberaForgotPasswordSemToken() throws Exception {
        Result result = execute("POST", "/api/auth/forgot-password");

        assertTrue(result.chainCalled());
    }

    @Test
    void liberaResetPasswordSemToken() throws Exception {
        Result result = execute("POST", "/api/auth/reset-password");

        assertTrue(result.chainCalled());
    }

    @Test
    void naoLiberaRecuperacaoDeSenhaComOutroMetodo() throws Exception {
        Result forgot = execute("GET", "/api/auth/forgot-password");
        Result reset = execute("GET", "/api/auth/reset-password");

        assertFalse(forgot.chainCalled());
        assertEquals(401, forgot.status());
        assertFalse(reset.chainCalled());
        assertEquals(401, reset.status());
    }

    @Test
    void continuaBloqueandoRotaProtegidaSemToken() throws Exception {
        Result result = execute("GET", "/api/auth/me");

        assertFalse(result.chainCalled());
        assertEquals(401, result.status());
    }

    @Test
    void tokenDeProfissionalDesativadoEhRevogadoNaHora() throws Exception {
        UUID tenantId = UUID.randomUUID();
        UserAccount user = new UserAccount(tenantId, Role.PROFESSIONAL, "Ex-funcionário",
                "ex@exemplo.com", null, "hash");
        setId(user, UUID.randomUUID());
        user.setActive(false);
        AuthFilter revokingFilter = newFilter(Optional.of(user));
        String token = jwt.issue(new AuthPrincipal(user.getId(), tenantId, Role.PROFESSIONAL),
                java.time.Duration.ofHours(12));

        Result result = execute(revokingFilter, "GET", "/api/auth/me", "Bearer " + token);

        assertFalse(result.chainCalled());
        assertEquals(401, result.status());
    }

    private AuthFilter newFilter(Optional<UserAccount> user) {
        RevokedSessions nothingRevoked = proxy(RevokedSessions.class,
                (proxy, method, args) -> defaultValue(method.getReturnType()));
        // Aceite de termos desligado aqui: a exigência é coberta em LgpdIntegrationTest.
        com.agenda_api.legal.LegalService legal = new com.agenda_api.legal.LegalService(null, null, CLOCK, false,
                "1", "2026-12-30", "https://exemplo.test/termos", "1", "2026-12-30", "https://exemplo.test/privacidade", "1", "1");
        return new AuthFilter(jwt, usersReturning(user), nothingRevoked, legal, "http://localhost:5173", "http://localhost:5173");
    }

    private Result execute(String method, String path) throws Exception {
        return execute(filter, method, path, null);
    }

    private Result execute(AuthFilter target, String method, String path, String authorization) throws Exception {
        AtomicBoolean chainCalled = new AtomicBoolean(false);
        AtomicInteger status = new AtomicInteger(200);

        HttpServletRequest request = proxy(HttpServletRequest.class, (proxy, invokedMethod, args) -> switch (invokedMethod.getName()) {
            case "getMethod" -> method;
            case "getRequestURI" -> path;
            case "getHeader" -> authorization;
            default -> defaultValue(invokedMethod.getReturnType());
        });

        StringWriter body = new StringWriter();
        PrintWriter writer = new PrintWriter(body);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ServletOutputStream outputStream = new ServletOutputStream() {
            @Override
            public void write(int b) {
                output.write(b);
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setWriteListener(jakarta.servlet.WriteListener writeListener) {
                // Não usado pelo filtro.
            }
        };

        HttpServletResponse response = proxy(HttpServletResponse.class, (proxy, invokedMethod, args) -> switch (invokedMethod.getName()) {
            case "setStatus" -> {
                status.set((Integer) args[0]);
                yield null;
            }
            case "getWriter" -> writer;
            case "getOutputStream" -> outputStream;
            default -> defaultValue(invokedMethod.getReturnType());
        });

        FilterChain chain = (servletRequest, servletResponse) -> chainCalled.set(true);
        target.doFilter(request, response, chain);
        writer.flush();

        return new Result(chainCalled.get(), status.get());
    }

    private static UserRepository usersReturning(Optional<UserAccount> user) {
        return proxy(UserRepository.class, (proxy, method, args) -> switch (method.getName()) {
            case "findById" -> user;
            default -> defaultValue(method.getReturnType());
        });
    }

    private static void setId(UserAccount user, UUID id) throws Exception {
        var field = UserAccount.class.getDeclaredField("id");
        field.setAccessible(true);
        field.set(user, id);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, java.lang.reflect.InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler);
    }

    private static Object defaultValue(Class<?> type) {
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

    private record Result(boolean chainCalled, int status) {
    }
}
