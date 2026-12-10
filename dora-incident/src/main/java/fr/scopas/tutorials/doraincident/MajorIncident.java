package fr.scopas.tutorials.doraincident;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Is an ICT-related incident major under DORA? Delegated Regulation (EU) 2024/1772, Article 8:
 * critical services affected (Article 6) AND (a malicious access that may cause data losses, Article 9(5)(b),
 * OR at least two of the other thresholds of Article 9). Then the reporting time limits of
 * Delegated Regulation (EU) 2025/301, Article 5.
 * Same rules as the free classifier on https://scopas.fr/en/tools/dora-major-incident-classifier/.
 * A support tool, not legal advice: the classification stays with the financial entity.
 */
public final class MajorIncident {

    /** The criteria of Article 9, each met or not. */
    public enum Criterion { CLIENTS, REPUTATION, DURATION, GEOGRAPHY, DATA_LOSSES, ECONOMIC }

    /** What is known about the incident; numbers left at 0 count as unknown (not met). */
    public record Facts(
            boolean criticalServices,        // Article 6
            boolean maliciousAccess,         // Article 9(5)(b)
            long clientsAffected, long clientsTotal,
            long counterpartsAffected, long counterpartsTotal,
            long transactionsAffected, long transactionsDailyAverage,
            double amountAffected, double amountDailyAverage,
            boolean relevantClientsAffected, // Article 1(3)
            boolean reputation,              // Article 2
            double durationHours, double downtimeHours,
            int memberStates,
            boolean dataLosses,              // Article 9(5)(a)
            double costEuros) {
    }

    public record Result(boolean major, List<Criterion> met) {
    }

    private MajorIncident() {
    }

    public static List<Criterion> criteriaMet(Facts f) {
        List<Criterion> met = new ArrayList<>();
        boolean clients = f.clientsAffected() > 100_000
                || share(f.clientsAffected(), f.clientsTotal()) > 0.10
                || share(f.counterpartsAffected(), f.counterpartsTotal()) > 0.30
                || share(f.transactionsAffected(), f.transactionsDailyAverage()) > 0.10
                || share(f.amountAffected(), f.amountDailyAverage()) > 0.10
                || f.relevantClientsAffected();
        if (clients) {
            met.add(Criterion.CLIENTS);                                   // Article 9(1)
        }
        if (f.reputation()) {
            met.add(Criterion.REPUTATION);                                // Article 9(2)
        }
        if (f.durationHours() > 24 || f.downtimeHours() > 2) {
            met.add(Criterion.DURATION);                                  // Article 9(3)
        }
        if (f.memberStates() >= 2) {
            met.add(Criterion.GEOGRAPHY);                                 // Article 9(4)
        }
        if (f.dataLosses()) {
            met.add(Criterion.DATA_LOSSES);                               // Article 9(5)(a)
        }
        if (f.costEuros() > 100_000) {
            met.add(Criterion.ECONOMIC);                                  // Article 9(6)
        }
        return met;
    }

    public static Result classify(Facts f) {
        List<Criterion> met = criteriaMet(f);
        boolean major = f.criticalServices() && (f.maliciousAccess() || met.size() >= 2);
        return new Result(major, met);
    }

    private static double share(double part, double whole) {
        return whole > 0 ? part / whole : 0;
    }

    /** Latest times for the initial notification and the intermediate report (Article 5 of 2025/301). */
    public record Deadlines(LocalDateTime initialNotification, LocalDateTime intermediateReport) {
    }

    /**
     * Initial notification: within 4 hours of classification, and no later than 24 hours after becoming aware;
     * if the incident is classified more than 24 hours after awareness, 4 hours from classification (Article 5(2)).
     * Intermediate report: 72 hours after the initial notification (here assumed sent at the deadline).
     * Final report: one month after the latest intermediate report, not computed here.
     */
    public static Deadlines deadlines(LocalDateTime aware, LocalDateTime classified) {
        LocalDateTime fourHours = classified.plusHours(4);
        LocalDateTime oneDay = aware.plusHours(24);
        LocalDateTime initial = classified.isAfter(oneDay) || fourHours.isBefore(oneDay) ? fourHours : oneDay;
        return new Deadlines(initial, initial.plusHours(72));
    }
}
