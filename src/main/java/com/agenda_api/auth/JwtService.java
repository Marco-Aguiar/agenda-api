package com.agenda_api.auth;

import com.agenda_api.common.Json;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/** Emite e valida tokens JWT assinados com HMAC-SHA256 (JDK puro). */
@Component
public class JwtService {

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final String HEADER = B64.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));

    private final byte[] secret;
    private final Clock clock;

    public JwtService(@Value("${agenda.jwt.secret}") String secret, Clock clock) {
        if (secret == null || secret.isBlank()
                || secret.equals("dev-only-secret-change-me-in-production-please")) {
            throw new IllegalStateException("Defina JWT_SECRET com um valor próprio, longo e aleatório");
        }
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("agenda.jwt.secret precisa ter pelo menos 32 caracteres");
        }
        this.secret = bytes;
        this.clock = clock;
    }

    public String issue(AuthPrincipal principal, Duration ttl) {
        long exp = clock.instant().plus(ttl).getEpochSecond();
        String json = "{\"sub\":\"" + principal.subjectId() + "\",\"tid\":\"" + principal.tenantId()
                + "\",\"role\":\"" + principal.role().name() + "\",\"exp\":" + exp + "}";
        String unsigned = HEADER + "." + B64.encodeToString(json.getBytes(StandardCharsets.UTF_8));
        return unsigned + "." + sign(unsigned);
    }

    public Optional<AuthPrincipal> parse(String token) {
        try {
            String[] parts = token.split("\\.");
            if (parts.length != 3 || !parts[0].equals(HEADER)) return Optional.empty();
            byte[] expected = sign(parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8);
            if (!MessageDigest.isEqual(expected, parts[2].getBytes(StandardCharsets.UTF_8))) return Optional.empty();

            Object claims = Json.parse(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
            long exp = ((Number) Json.path(claims, "exp")).longValue();
            if (clock.instant().getEpochSecond() >= exp) return Optional.empty();
            return Optional.of(new AuthPrincipal(
                    UUID.fromString((String) Json.path(claims, "sub")),
                    UUID.fromString((String) Json.path(claims, "tid")),
                    Role.valueOf((String) Json.path(claims, "role"))));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private String sign(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return B64.encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
