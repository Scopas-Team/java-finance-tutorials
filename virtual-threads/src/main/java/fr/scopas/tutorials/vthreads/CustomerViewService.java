package fr.scopas.tutorials.vthreads;

import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;

/** Calls three slow back ends in parallel, one virtual thread each. */
public class CustomerViewService {

    public record KycRecord(String customerId, String status) {
    }

    public record Score(String customerId, int value) {
    }

    public record Account(String iban) {
    }

    public record CustomerView(KycRecord kyc, Score score, List<Account> accounts) {
    }

    /** The three back ends, blocking calls (HTTP, JDBC...). */
    public interface Backends {
        KycRecord kyc(String customerId) throws InterruptedException;

        Score score(String customerId) throws InterruptedException;

        List<Account> accounts(String customerId) throws InterruptedException;
    }

    private final Backends backends;
    private final Semaphore scoringLimit;

    /** @param scoringPermits how many scoring calls may run at once: the scoring service is fragile */
    public CustomerViewService(Backends backends, int scoringPermits) {
        this.backends = backends;
        this.scoringLimit = new Semaphore(scoringPermits);
    }

    public CustomerView customerView(String customerId) throws InterruptedException, ExecutionException {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<KycRecord> kyc = executor.submit(() -> backends.kyc(customerId));
            Future<Score> score = executor.submit(() -> score(customerId));
            Future<List<Account>> accounts = executor.submit(() -> backends.accounts(customerId));
            return new CustomerView(kyc.get(), score.get(), accounts.get());
        }
    }

    /** Virtual threads are cheap, the back end is not: a semaphore caps the concurrent calls. */
    Score score(String customerId) throws InterruptedException {
        scoringLimit.acquire();
        try {
            return backends.score(customerId);
        } finally {
            scoringLimit.release();
        }
    }
}
