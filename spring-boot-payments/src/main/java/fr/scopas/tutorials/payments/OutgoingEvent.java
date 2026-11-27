package fr.scopas.tutorials.payments;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.time.Instant;

/** The transactional outbox: an event saved in the same transaction as the transfer, published later. */
@Entity
public class OutgoingEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String eventKey;

    @Column(nullable = false, length = 4000)
    private String payload;

    @Column(nullable = false)
    private boolean published;

    @Column(nullable = false)
    private Instant createdAt;

    protected OutgoingEvent() {
    }

    public static OutgoingEvent transferCreated(Transfer transfer) {
        OutgoingEvent e = new OutgoingEvent();
        e.eventKey = transfer.getDebtorIban();   // one key per account: events stay in order in Kafka
        e.payload = """
                {"type":"TransferCreated","transferId":%d,"debtorIban":"%s","creditorIban":"%s","amount":"%s","currency":"%s"}"""
                .formatted(transfer.getId(), transfer.getDebtorIban(), transfer.getCreditorIban(),
                        transfer.getAmount().toPlainString(), transfer.getCurrency());
        e.createdAt = Instant.now();
        return e;
    }

    public void markPublished() {
        published = true;
    }

    public Long getId() {
        return id;
    }

    public String getKey() {
        return eventKey;
    }

    public String getPayload() {
        return payload;
    }

    public boolean isPublished() {
        return published;
    }
}
