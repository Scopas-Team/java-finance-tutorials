package fr.scopas.tutorials.doraincident;

import static org.assertj.core.api.Assertions.assertThat;

import fr.scopas.tutorials.doraincident.MajorIncident.Criterion;
import fr.scopas.tutorials.doraincident.MajorIncident.Facts;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class MajorIncidentTest {

    static Facts facts(boolean critical, boolean access, long clients, double cost) {
        return new Facts(critical, access, clients, 0, 0, 0, 0, 0, 0, 0, false, false, 0, 0, 0, false, cost);
    }

    @Test
    void twoThresholdsMakeItMajor() {
        var r = MajorIncident.classify(facts(true, false, 150_000, 250_000));
        assertThat(r.met()).containsExactly(Criterion.CLIENTS, Criterion.ECONOMIC);
        assertThat(r.major()).isTrue();
    }

    @Test
    void oneThresholdIsNotEnough() {
        assertThat(MajorIncident.classify(facts(true, false, 150_000, 0)).major()).isFalse();
    }

    @Test
    void maliciousAccessIsEnoughOnItsOwn() {
        assertThat(MajorIncident.classify(facts(true, true, 0, 0)).major()).isTrue();
    }

    @Test
    void criticalServicesAreRequired() {
        assertThat(MajorIncident.classify(facts(false, true, 150_000, 250_000)).major()).isFalse();
    }

    @Test
    void sharesAndDowntime() {
        var f = new Facts(true, false, 1_100, 10_000, 0, 0, 0, 0, 0, 0, false, false, 3, 2.5, 1, false, 0);
        assertThat(MajorIncident.criteriaMet(f)).containsExactly(Criterion.CLIENTS, Criterion.DURATION);
    }

    @Test
    void deadlines() {
        var aware = LocalDateTime.of(2026, 12, 10, 9, 0);
        // classified 6 hours later: 4 hours from classification
        var d = MajorIncident.deadlines(aware, aware.plusHours(6));
        assertThat(d.initialNotification()).isEqualTo(LocalDateTime.of(2026, 12, 10, 19, 0));
        assertThat(d.intermediateReport()).isEqualTo(LocalDateTime.of(2026, 12, 13, 19, 0));
        // classified 22 hours later: capped at 24 hours after awareness
        assertThat(MajorIncident.deadlines(aware, aware.plusHours(22)).initialNotification()).isEqualTo(aware.plusHours(24));
        // classified 2 days later: 4 hours from classification (Article 5(2))
        assertThat(MajorIncident.deadlines(aware, aware.plusHours(54)).initialNotification()).isEqualTo(aware.plusHours(58));
    }
}
