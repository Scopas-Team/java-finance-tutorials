package fr.scopas.tutorials.payments;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publishes the outbox to Kafka. An event is marked published only after Kafka's acknowledgement:
 * if the application stops in between, the event is sent again (at least once), so consumers must be idempotent.
 */
@Component
class OutboxPublisher {

    private final OutgoingEventRepository outbox;
    private final KafkaTemplate<String, String> kafka;

    OutboxPublisher(OutgoingEventRepository outbox, KafkaTemplate<String, String> kafka) {
        this.outbox = outbox;
        this.kafka = kafka;
    }

    @Scheduled(fixedDelay = 1000)
    @Transactional
    public void publish() {
        for (OutgoingEvent e : outbox.findTop100ByPublishedFalseOrderByIdAsc()) {
            kafka.send("transfers", e.getKey(), e.getPayload()).join();   // waits for Kafka's ack
            e.markPublished();
        }
    }
}

/** Scheduling can be switched off (outbox.scheduling.enabled=false), for tests or a dedicated publisher instance. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "outbox.scheduling.enabled", havingValue = "true", matchIfMissing = true)
class SchedulingConfig {
}
