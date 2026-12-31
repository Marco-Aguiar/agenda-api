package com.agenda_api.auth;

import java.time.Duration;

/** Tokens encerrados por logout: deixam de valer antes de expirar, por cookie ou por Bearer. */
public interface RevokedSessions {

    void revoke(String token, Duration ttl);

    boolean isRevoked(String token);
}
