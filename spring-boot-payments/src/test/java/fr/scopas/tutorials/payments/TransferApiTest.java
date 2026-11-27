package fr.scopas.tutorials.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * The API end to end, on an in-memory H2 database and a mocked Kafka: runs anywhere, no Docker needed.
 * TransferIdempotencyIT runs the same idea against a real PostgreSQL in a container.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:payments;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "outbox.scheduling.enabled=false"
})
class TransferApiTest {

    @Autowired
    TestRestTemplate rest;

    @Autowired
    TransferRepository transfers;

    @Autowired
    OutgoingEventRepository outbox;

    @Autowired
    OutboxPublisher publisher;

    @MockitoBean
    KafkaTemplate<String, String> kafka;

    @BeforeEach
    void clean() {
        outbox.deleteAll();
        transfers.deleteAll();
    }

    static TransferRequest validRequest() {
        return new TransferRequest("FR7630006000011234567890189", "DE89370400440532013000",
                new BigDecimal("1250.00"), "EUR", "Invoice 2026-118");
    }

    private ResponseEntity<String> post(UUID key, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", key.toString());
        return rest.postForEntity("/transfers", new HttpEntity<>(body, headers), String.class);
    }

    @Test
    void replayedRequestCreatesOnlyOneTransfer() {
        UUID key = UUID.randomUUID();
        var first = post(key, validRequest());
        var second = post(key, validRequest());

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getBody()).isEqualTo(first.getBody());
        assertThat(transfers.count()).isEqualTo(1);
        assertThat(outbox.count()).isEqualTo(1);
    }

    @Test
    void sameKeyForAnotherRequestIsAConflict() {
        UUID key = UUID.randomUUID();
        post(key, validRequest());
        var other = new TransferRequest("FR7630006000011234567890189", "DE89370400440532013000",
                new BigDecimal("9999.00"), "EUR", "Invoice 2026-118");

        var response = post(key, other);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getHeaders().getContentType()).hasToString("application/problem+json");
        assertThat(response.getBody()).contains("Idempotency key reused");
        assertThat(transfers.count()).isEqualTo(1);
    }

    @Test
    void sameAmountWrittenDifferentlyIsTheSameRequest() {
        UUID key = UUID.randomUUID();
        post(key, validRequest());
        var sameAmount = new TransferRequest("FR7630006000011234567890189", "DE89370400440532013000",
                new BigDecimal("1250"), "EUR", "Invoice 2026-118");
        assertThat(post(key, sameAmount).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(transfers.count()).isEqualTo(1);
    }

    @Test
    void invalidRequestIsRejected() {
        var response = post(UUID.randomUUID(), Map.of(
                "debtorIban", "not an iban",
                "creditorIban", "DE89370400440532013000",
                "amount", "-5",
                "currency", "EUR"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(transfers.count()).isZero();
    }

    @Test
    void missingIdempotencyKeyIsRejected() {
        var response = rest.postForEntity("/transfers", validRequest(), String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void outboxIsPublishedThenMarked() {
        when(kafka.send(anyString(), anyString(), anyString())).thenReturn(CompletableFuture.completedFuture(null));
        post(UUID.randomUUID(), validRequest());

        publisher.publish();

        verify(kafka).send(eq("transfers"), eq("FR7630006000011234567890189"), anyString());
        assertThat(outbox.findTop100ByPublishedFalseOrderByIdAsc()).isEmpty();
    }

    @Test
    void kafkaDownLeavesTheEventInTheOutbox() {
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker unavailable")));
        post(UUID.randomUUID(), validRequest());

        try {
            publisher.publish();
        } catch (RuntimeException expected) {
            // the scheduler logs it and tries again a second later
        }
        assertThat(outbox.findTop100ByPublishedFalseOrderByIdAsc()).hasSize(1);
    }
}
