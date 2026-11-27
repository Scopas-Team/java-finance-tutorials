package fr.scopas.tutorials.payments;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.Instant;
import java.util.UUID;

/** An idempotency key already used, the fingerprint of its request and the response it got. */
@Entity
public class ProcessedRequest {

    @Id
    private UUID idempotencyKey;

    @Column(nullable = false, length = 64)
    private String fingerprint;

    @Column(nullable = false)
    private Long transferId;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(nullable = false)
    private Instant createdAt;

    protected ProcessedRequest() {
    }

    public ProcessedRequest(UUID key, String fingerprint, TransferCreated result) {
        this.idempotencyKey = key;
        this.fingerprint = fingerprint;
        this.transferId = result.transferId();
        this.status = result.status();
        this.createdAt = Instant.now();
    }

    public String getFingerprint() {
        return fingerprint;
    }

    public TransferCreated getResult() {
        return new TransferCreated(transferId, status);
    }
}
