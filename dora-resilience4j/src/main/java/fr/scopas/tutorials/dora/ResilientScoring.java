package fr.scopas.tutorials.dora;

import fr.scopas.tutorials.dora.ScoringClient.Score;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.decorators.Decorators;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The scoring call protected by a circuit breaker, a retry and a fallback, as DORA expects. */
public class ResilientScoring {

    private static final Logger LOG = LoggerFactory.getLogger(ResilientScoring.class);

    private final ScoringClient scoring;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;

    public ResilientScoring(ScoringClient scoring) {
        this.scoring = scoring;
        this.circuitBreaker = CircuitBreaker.of("scoring", CircuitBreakerConfig.custom()
                .slidingWindowSize(20)                              // over the last 20 calls
                .failureRateThreshold(50)                           // open above 50% failures
                .slowCallDurationThreshold(Duration.ofSeconds(2))
                .slowCallRateThreshold(50)                          // or 50% slow calls
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .build());
        this.retry = Retry.of("scoring", RetryConfig.custom()
                .maxAttempts(3)
                .waitDuration(Duration.ofMillis(200))
                .build());

        // Every state change is an ICT event worth logging (DORA incident detection)
        circuitBreaker.getEventPublisher().onStateTransition(e ->
                LOG.warn("circuit breaker {}: {}", e.getCircuitBreakerName(), e.getStateTransition()));
    }

    public Score score(String customerId) {
        Supplier<Score> call = Decorators.ofSupplier(() -> scoring.score(customerId))
                .withCircuitBreaker(circuitBreaker)
                .withRetry(retry)
                .withFallback(List.of(CallNotPermittedException.class, UncheckedIOException.class),
                        e -> Score.unavailable())
                .decorate();
        return call.get();
    }

    public CircuitBreaker circuitBreaker() {
        return circuitBreaker;
    }
}
