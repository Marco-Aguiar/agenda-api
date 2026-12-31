package com.agenda_api.common;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class HeartbeatTest {

    @Test
    void pingaAUrlConfiguradaNoMaximoUmaVezPorMinuto() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        CountDownLatch first = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ping", exchange -> {
            hits.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
            first.countDown();
        });
        server.start();
        try {
            Heartbeat heartbeat = new Heartbeat("http://127.0.0.1:" + server.getAddress().getPort() + "/ping");
            heartbeat.jobsOk();
            heartbeat.jobsOk();

            assertThat(first.await(5, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(200);
            assertThat(hits.get()).isEqualTo(1);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void semUrlOuComMonitorForaDoArNaoLanca() {
        assertThatCode(() -> new Heartbeat("").jobsOk()).doesNotThrowAnyException();
        assertThatCode(() -> new Heartbeat("http://127.0.0.1:1/ping").jobsOk()).doesNotThrowAnyException();
    }
}
