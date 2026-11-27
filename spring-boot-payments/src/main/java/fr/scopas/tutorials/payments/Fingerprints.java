package fr.scopas.tutorials.payments;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** A stable fingerprint of a request, to detect an idempotency key reused for a different request. */
final class Fingerprints {

    private Fingerprints() {
    }

    static String sha256(TransferRequest r) {
        // 100.0 and 100.00 are the same amount: normalise before hashing
        String canonical = String.join("|", r.debtorIban(), r.creditorIban(),
                r.amount().stripTrailingZeros().toPlainString(), r.currency(),
                r.reference() == null ? "" : r.reference());
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
