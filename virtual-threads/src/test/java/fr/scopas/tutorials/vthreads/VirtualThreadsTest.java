package fr.scopas.tutorials.vthreads;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import fr.scopas.tutorials.vthreads.CustomerViewService.Account;
import fr.scopas.tutorials.vthreads.CustomerViewService.KycRecord;
import fr.scopas.tutorials.vthreads.CustomerViewService.Score;
import fr.scopas.tutorials.vthreads.PaymentConsumer.Payment;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.consumer.OffsetResetStrategy;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;

class VirtualThreadsTest {

    /** Back ends that each take 200 ms, and record how many scoring calls run at once. */
    static final class SlowBackends implements CustomerViewService.Backends {
        final AtomicInteger scoringNow = new AtomicInteger();
        final AtomicInteger scoringMax = new AtomicInteger();

        @Override
        public KycRecord kyc(String id) throws InterruptedException {
            Thread.sleep(200);
            return new KycRecord(id, "VALIDATED");
        }

        @Override
        public Score score(String id) throws InterruptedException {
            scoringMax.accumulateAndGet(scoringNow.incrementAndGet(), Math::max);
            try {
                Thread.sleep(200);
                return new Score(id, 720);
            } finally {
                scoringNow.decrementAndGet();
            }
        }

        @Override
        public List<Account> accounts(String id) throws InterruptedException {
            Thread.sleep(200);
            return List.of(new Account("FR7630006000011234567890189"));
        }
    }

    @Test
    void threeCallsInParallel() throws Exception {
        var service = new CustomerViewService(new SlowBackends(), 20);
        long start = System.nanoTime();
        var view = service.customerView("C42");
        Duration took = Duration.ofNanos(System.nanoTime() - start);
        assertThat(view.kyc().status()).isEqualTo("VALIDATED");
        assertThat(took).isLessThan(Duration.ofMillis(550));   // in sequence it would take 600 ms
    }

    @Test
    void tenThousandBlockingTasks() {
        long start = System.nanoTime();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 10_000; i++) {
                executor.submit(() -> {
                    Thread.sleep(100);
                    return null;
                });
            }
        }
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void semaphoreCapsTheScoringCalls() throws Exception {
        var backends = new SlowBackends();
        var service = new CustomerViewService(backends, 5);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 50; i++) {
                String id = "C" + i;
                executor.submit(() -> service.score(id));
            }
        }
        assertThat(backends.scoringMax.get()).isEqualTo(5);
    }

    private static List<ConsumerRecord<String, Payment>> records(String... accounts) {
        List<ConsumerRecord<String, Payment>> list = new ArrayList<>();
        for (int i = 0; i < accounts.length; i++) {
            list.add(new ConsumerRecord<>("payments", 0, i, accounts[i], new Payment("P" + i, accounts[i], BigDecimal.TEN)));
        }
        return list;
    }

    @Test
    void eventsOfOneAccountStayInOrder() {
        Map<String, List<String>> seen = new ConcurrentHashMap<>();
        var consumer = new PaymentConsumer(new MockConsumer<>(OffsetResetStrategy.EARLIEST), p -> {
            sleep(5);
            seen.computeIfAbsent(p.account(), k -> Collections.synchronizedList(new ArrayList<>())).add(p.id());
        });
        consumer.processBatch(records("A", "B", "A", "C", "B", "A"));
        assertThat(seen.get("A")).containsExactly("P0", "P2", "P5");
        assertThat(seen.get("B")).containsExactly("P1", "P4");
        assertThat(seen.get("C")).containsExactly("P3");
    }

    @Test
    void commitsOnlyAfterTheBatchSucceeds() {
        TopicPartition partition = new TopicPartition("payments", 0);
        MockConsumer<String, Payment> mock = new MockConsumer<>(OffsetResetStrategy.EARLIEST);
        mock.subscribe(List.of("payments"));
        mock.rebalance(List.of(partition));
        mock.updateBeginningOffsets(Map.of(partition, 0L));
        records("A", "B", "A").forEach(mock::addRecord);

        AtomicInteger processed = new AtomicInteger();
        var ok = new PaymentConsumer(mock, p -> processed.incrementAndGet());
        ok.pollOnce();
        assertThat(processed).hasValue(3);
        assertThat(mock.committed(java.util.Set.of(partition)).get(partition)).isEqualTo(new OffsetAndMetadata(3));
    }

    @Test
    void failureMeansNoCommit() {
        TopicPartition partition = new TopicPartition("payments", 0);
        MockConsumer<String, Payment> mock = new MockConsumer<>(OffsetResetStrategy.EARLIEST);
        mock.subscribe(List.of("payments"));
        mock.rebalance(List.of(partition));
        mock.updateBeginningOffsets(Map.of(partition, 0L));
        records("A", "B").forEach(mock::addRecord);

        var failing = new PaymentConsumer(mock, p -> {
            if (p.account().equals("B")) {
                throw new IllegalStateException("core banking unavailable");
            }
        });
        assertThatThrownBy(failing::pollOnce).hasMessageContaining("offsets not committed");
        assertThat(mock.committed(java.util.Set.of(partition)).get(partition)).isNull();
    }

    @Test
    void scopedValueFollowsTheCall() {
        assertThat(Correlation.current()).isEqualTo("none");
        assertThat(Correlation.withId("req-123", Correlation::current)).isEqualTo("req-123");
        assertThat(Correlation.current()).isEqualTo("none");
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
