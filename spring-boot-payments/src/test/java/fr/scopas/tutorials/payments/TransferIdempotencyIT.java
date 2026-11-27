package fr.scopas.tutorials.payments;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** The tutorial's test, against a real PostgreSQL. Skipped when Docker is not available. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "outbox.scheduling.enabled=false")
@Testcontainers(disabledWithoutDocker = true)
class TransferIdempotencyIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired
    TestRestTemplate rest;

    @Autowired
    TransferRepository transfers;

    @MockitoBean
    KafkaTemplate<String, String> kafka;

    @Test
    void replayedRequestCreatesOnlyOneTransfer() {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", UUID.randomUUID().toString());
        HttpEntity<TransferRequest> request = new HttpEntity<>(TransferApiTest.validRequest(), headers);

        var first = rest.postForEntity("/transfers", request, TransferCreated.class);
        var second = rest.postForEntity("/transfers", request, TransferCreated.class);

        assertThat(second.getBody()).isEqualTo(first.getBody());
        assertThat(transfers.count()).isEqualTo(1);
    }
}
