package fr.scopas.tutorials.dora;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** A blocking HTTP client for a scoring service, with explicit timeouts: never wait forever. */
public class ScoringClient {

    public record Score(int value, boolean available) {
        public static Score unavailable() {
            return new Score(0, false);
        }
    }

    private final HttpClient client;
    private final URI baseUrl;
    private final Duration responseTimeout;

    public ScoringClient(URI baseUrl, Duration connectTimeout, Duration responseTimeout) {
        this.client = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
        this.baseUrl = baseUrl;
        this.responseTimeout = responseTimeout;
    }

    /** Production defaults from the tutorial: 2 s to connect, 3 s for the response. */
    public ScoringClient(URI baseUrl) {
        this(baseUrl, Duration.ofSeconds(2), Duration.ofSeconds(3));
    }

    public Score score(String customerId) {
        HttpRequest request = HttpRequest.newBuilder(baseUrl.resolve("/score/" + customerId))
                .timeout(responseTimeout)
                .GET()
                .build();
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new UncheckedIOException(new IOException("scoring answered HTTP " + response.statusCode()));
            }
            return new Score(Integer.parseInt(response.body().trim()), true);
        } catch (IOException e) {
            throw new UncheckedIOException(e);   // includes HttpTimeoutException
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        }
    }
}
