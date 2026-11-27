package fr.scopas.tutorials.payments;

import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class TransferService {

    private final TransferRepository transfers;
    private final ProcessedRequestRepository processedRequests;
    private final OutgoingEventRepository outbox;

    TransferService(TransferRepository transfers, ProcessedRequestRepository processedRequests,
                    OutgoingEventRepository outbox) {
        this.transfers = transfers;
        this.processedRequests = processedRequests;
        this.outbox = outbox;
    }

    /**
     * Creates the transfer, remembers the idempotency key and saves the outgoing event, all in one transaction.
     * Two concurrent requests with the same key: the primary key on processed_request makes the second fail.
     */
    @Transactional
    public TransferCreated create(UUID key, TransferRequest request) {
        String fingerprint = Fingerprints.sha256(request);

        Optional<ProcessedRequest> existing = processedRequests.findById(key);
        if (existing.isPresent()) {
            if (!existing.get().getFingerprint().equals(fingerprint)) {
                throw new KeyReusedException(key);          // same key, different request
            }
            return existing.get().getResult();              // replay: same response, no new debit
        }

        Transfer transfer = transfers.save(Transfer.from(request));
        TransferCreated result = new TransferCreated(transfer.getId(), transfer.getStatus());

        processedRequests.save(new ProcessedRequest(key, fingerprint, result));
        outbox.save(OutgoingEvent.transferCreated(transfer));
        return result;
    }

    static class KeyReusedException extends RuntimeException {
        KeyReusedException(UUID key) {
            super("idempotency key reused: " + key);
        }
    }
}
