package com.agenda_api.integration;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/**
 * Implementação Redis do estado OAuth.
 *
 * O state enviado ao Google tem 256 bits aleatórios. No Redis guardamos apenas
 * o hash dele como chave, com TTL curto. A leitura usa GETDEL, portanto o
 * mesmo state não pode ser reutilizado nem em callbacks concorrentes.
 */
@Component
class RedisGoogleOAuthStateStore implements GoogleOAuthStateStore {

    private static final Duration TTL = Duration.ofMinutes(10);
    private static final String KEY_PREFIX = "agenda:google-oauth-state:";

    private final StringRedisTemplate redis;
    private final SecureRandom secureRandom = new SecureRandom();

    RedisGoogleOAuthStateStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public String issue(PendingConnection pendingConnection) {
        byte[] random = new byte[32];
        secureRandom.nextBytes(random);
        String state = Base64.getUrlEncoder().withoutPadding().encodeToString(random);

        String value = pendingConnection.tenantId()
                + ":" + pendingConnection.professionalId()
                + ":" + pendingConnection.userId();

        redis.opsForValue().set(key(state), value, TTL);
        return state;
    }

    @Override
    public Optional<PendingConnection> consume(String state) {
        if (state == null || state.isBlank()) {
            return Optional.empty();
        }

        String value = redis.opsForValue().getAndDelete(key(state));
        if (value == null) {
            return Optional.empty();
        }

        String[] parts = value.split(":");
        if (parts.length != 3) {
            return Optional.empty();
        }

        try {
            return Optional.of(new PendingConnection(
                    UUID.fromString(parts[0]),
                    UUID.fromString(parts[1]),
                    UUID.fromString(parts[2])));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static String key(String state) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(state.getBytes(StandardCharsets.UTF_8));
            return KEY_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 não disponível", e);
        }
    }
}
