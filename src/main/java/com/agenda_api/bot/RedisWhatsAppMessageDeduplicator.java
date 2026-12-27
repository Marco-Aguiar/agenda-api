package com.agenda_api.bot;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;

@Component
class RedisWhatsAppMessageDeduplicator implements WhatsAppMessageDeduplicator {

    private static final Duration TTL = Duration.ofHours(24);
    private static final String KEY_PREFIX = "agenda:whatsapp-message:";

    private final StringRedisTemplate redis;

    RedisWhatsAppMessageDeduplicator(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public boolean claim(String messageId) {
        if (messageId == null || messageId.isBlank()) {
            return false;
        }
        Boolean claimed = redis.opsForValue().setIfAbsent(key(messageId), "1", TTL);
        return Boolean.TRUE.equals(claimed);
    }

    @Override
    public void release(String messageId) {
        if (messageId != null && !messageId.isBlank()) {
            redis.delete(key(messageId));
        }
    }

    private static String key(String messageId) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(messageId.getBytes(StandardCharsets.UTF_8));
            return KEY_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 não disponível", e);
        }
    }
}
