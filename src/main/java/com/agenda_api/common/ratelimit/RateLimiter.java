package com.agenda_api.common.ratelimit;

import java.time.Duration;

public interface RateLimiter {

    /** Registra uma tentativa e devolve true se ela ainda está dentro do limite. */
    boolean tryAcquire(String key, int limit, Duration window);
}
