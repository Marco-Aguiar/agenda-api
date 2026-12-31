package com.agenda_api.auth;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;

/** Guarda só o hash do token, pelo tempo máximo que ele ainda poderia valer. */
@Component
class RedisRevokedSessions implements RevokedSessions {

    private final StringRedisTemplate redis;

    RedisRevokedSessions(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void revoke(String token, Duration ttl) {
        redis.opsForValue().set(key(token), "1", ttl);
    }

    @Override
    public boolean isRevoked(String token) {
        return Boolean.TRUE.equals(redis.hasKey(key(token)));
    }

    private static String key(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return "revoked-session:" + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
