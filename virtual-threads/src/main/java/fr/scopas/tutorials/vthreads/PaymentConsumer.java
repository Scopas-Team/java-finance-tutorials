package fr.scopas.tutorials.vthreads;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;

/**
 * A multi-threaded Kafka consumer with virtual threads: the accounts of a batch are processed in parallel,
 * the events of one account in order, and offsets are committed only once the whole batch has succeeded.
 * Set enable.auto.commit=false. Processing must be idempotent: after a failure the batch is read again.
 */
public class PaymentConsumer implements Runnable {

    public record Payment(String id, String account, BigDecimal amount) {
    }

    private final org.apache.kafka.clients.consumer.Consumer<String, Payment> consumer;
    private final Consumer<Payment> process;
    private volatile boolean running = true;

    public PaymentConsumer(org.apache.kafka.clients.consumer.Consumer<String, Payment> consumer, Consumer<Payment> process) {
        this.consumer = consumer;
        this.process = process;
    }

    @Override
    public void run() {
        consumer.subscribe(List.of("payments"));
        try {
            while (running) {
                pollOnce();
            }
        } finally {
            consumer.close();
        }
    }

    /** One poll, one batch, one commit. */
    void pollOnce() {
        ConsumerRecords<String, Payment> records = consumer.poll(Duration.ofMillis(500));
        if (records.isEmpty()) {
            return;
        }
        processBatch(records);
        consumer.commitSync();
    }

    void processBatch(Iterable<ConsumerRecord<String, Payment>> records) {
        // 1. Group by key (the account number), keeping the read order
        Map<String, List<Payment>> byAccount = new LinkedHashMap<>();
        for (ConsumerRecord<String, Payment> r : records) {
            byAccount.computeIfAbsent(r.key(), k -> new ArrayList<>()).add(r.value());
        }

        // 2. One virtual thread per account: accounts in parallel, one account's events in order
        List<Future<Void>> tasks = new ArrayList<>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (List<Payment> payments : byAccount.values()) {
                tasks.add(executor.submit(() -> {
                    for (Payment p : payments) {
                        process.accept(p);
                    }
                    return null;
                }));
            }
        } // waits for every task to finish

        // 3. A failure surfaces here, before the commit: the events will be read again
        for (Future<Void> t : tasks) {
            try {
                t.get();
            } catch (ExecutionException e) {
                throw new IllegalStateException("batch failed, offsets not committed", e.getCause());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted", e);
            }
        }
    }

    public void stop() {
        running = false;
        consumer.wakeup();
    }
}
