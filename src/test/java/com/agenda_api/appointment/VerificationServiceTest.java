package com.agenda_api.appointment;

import com.agenda_api.common.error.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class VerificationServiceTest {

    @Test
    void reenvioRespeitaMesmoLimiteDeCodigos() {
        VerificationCodeRepository codes = proxy((p, method, args) -> switch (method.getName()) {
            case "countByPhoneAndPurposeAndCreatedAtAfter" -> 3L;
            default -> defaultValue(method.getReturnType());
        });
        VerificationService service = new VerificationService(codes,
                Clock.fixed(Instant.parse("2027-01-12T12:00:00Z"), ZoneOffset.UTC));

        ApiException error = assertThrows(ApiException.class,
                () -> service.reissue("5515999999999", UUID.randomUUID()));

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, error.status());
    }

    private static VerificationCodeRepository proxy(java.lang.reflect.InvocationHandler handler) {
        return (VerificationCodeRepository) Proxy.newProxyInstance(
                VerificationCodeRepository.class.getClassLoader(),
                new Class<?>[]{VerificationCodeRepository.class}, handler);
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
}
