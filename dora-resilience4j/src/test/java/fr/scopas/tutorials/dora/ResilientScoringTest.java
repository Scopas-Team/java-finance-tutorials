package fr.scopas.tutorials.dora;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import fr.scopas.tutorials.dora.ScoringClient.Score;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A fake scoring service in the JDK's own HTTP server. The tutorial uses Toxiproxy to slow a real service down;
 * here the fake service sleeps, which tests the same behaviour without Docker.
 */
class ResilientScoringTest {

    private HttpServer server;
    private final AtomicLong delayMillis = new AtomicLong();
    private final AtomicInteger calls = new AtomicInteger();
    private ResilientScoring service;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/score/", exchange -> {
            calls.incrementAndGet();
            try {
                Thread.sleep(delayMillis.get());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] body = "720".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        URI url = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        // Short response timeout so that the test runs fast
        service = new ResilientScoring(new ScoringClient(url, Duration.ofSeconds(1), Duration.ofMillis(100)));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void healthyServiceAnswers() {
        assertThat(service.score("C-42")).isEqualTo(new Score(720, true));
        assertThat(service.circuitBreaker().getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void slowScoringTriggersFallbackThenOpensTheCircuit() {
        delayMillis.set(1_000);
        for (int i = 0; i < 20; i++) {
            assertThat(service.score("C-42")).isEqualTo(Score.unavailable());
        }
        assertThat(service.circuitBreaker().getState()).isEqualTo(CircuitBreaker.State.OPEN);

        // Once open, calls no longer reach the failing service: it gets time to recover
        int before = calls.get();
        assertThat(service.score("C-42")).isEqualTo(Score.unavailable());
        assertThat(calls.get()).isEqualTo(before);
    }
}
