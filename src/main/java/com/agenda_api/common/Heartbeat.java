package com.agenda_api.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Avisa um monitor externo (Healthchecks, UptimeRobot) de que os jobs continuam rodando.
 * Sem agenda.heartbeat.jobs-url, não faz nada. Se os pings pararem, o monitor é quem alerta.
 */
@Component
public class Heartbeat {

    private static final Logger log = LoggerFactory.getLogger(Heartbeat.class);
    private static final long MIN_INTERVAL_NANOS = Duration.ofSeconds(60).toNanos();

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final URI url;
    private volatile long lastPing = System.nanoTime() - MIN_INTERVAL_NANOS;

    public Heartbeat(@Value("${agenda.heartbeat.jobs-url:}") String url) {
        this.url = url == null || url.isBlank() ? null : URI.create(url.trim());
    }

    /** No máximo um ping por minuto. Não bloqueia e nunca lança; a URL não vai para o log. */
    public void jobsOk() {
        if (url == null || System.nanoTime() - lastPing < MIN_INTERVAL_NANOS) return;
        lastPing = System.nanoTime();
        HttpRequest request = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(10)).GET().build();
        http.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, error) -> {
            if (error != null) log.warn("Falha no heartbeat dos jobs: {}", error.getClass().getSimpleName());
            else if (response.statusCode() >= 400) log.warn("Heartbeat dos jobs respondeu {}", response.statusCode());
        });
    }
}
