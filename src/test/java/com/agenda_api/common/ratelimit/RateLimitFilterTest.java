package com.agenda_api.common.ratelimit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RateLimitFilterTest {

    @Test
    void bloqueiaLoginQuandoLimiteEstoura() throws Exception {
        RateLimitFilter filter = new RateLimitFilter((key, limit, window) -> false, false);
        Result result = execute(filter, "POST", "/api/auth/login");

        assertFalse(result.chainCalled());
        assertEquals(429, result.status());
    }

    @Test
    void naoLimitaLeituraNemRotaForaDaLista() throws Exception {
        RateLimitFilter filter = new RateLimitFilter((key, limit, window) -> false, false);

        assertTrue(execute(filter, "GET", "/api/auth/login").chainCalled());
        assertTrue(execute(filter, "POST", "/api/auth/me").chainCalled());
    }

    private Result execute(RateLimitFilter filter, String method, String path) throws Exception {
        AtomicBoolean chainCalled = new AtomicBoolean(false);
        AtomicInteger status = new AtomicInteger(200);
        HttpServletRequest request = proxy(HttpServletRequest.class, (p, invoked, args) -> switch (invoked.getName()) {
            case "getMethod" -> method;
            case "getRequestURI" -> path;
            case "getRemoteAddr" -> "203.0.113.10";
            default -> defaultValue(invoked.getReturnType());
        });
        PrintWriter writer = new PrintWriter(new StringWriter());
        HttpServletResponse response = proxy(HttpServletResponse.class, (p, invoked, args) -> switch (invoked.getName()) {
            case "setStatus" -> { status.set((Integer) args[0]); yield null; }
            case "getWriter" -> writer;
            default -> defaultValue(invoked.getReturnType());
        });
        FilterChain chain = (req, res) -> chainCalled.set(true);
        filter.doFilter(request, response, chain);
        return new Result(chainCalled.get(), status.get());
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

    private record Result(boolean chainCalled, int status) {}
}
