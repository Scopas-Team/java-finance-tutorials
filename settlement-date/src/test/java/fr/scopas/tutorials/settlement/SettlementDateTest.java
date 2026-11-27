package fr.scopas.tutorials.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class SettlementDateTest {

    @Test
    void isinCheckDigit() {
        assertThat(SettlementDate.isValidIsin("US0378331005")).isTrue(); // Apple
        assertThat(SettlementDate.isValidIsin("FR0000120271")).isTrue(); // TotalEnergies
        assertThat(SettlementDate.isValidIsin("US0378331006")).isFalse();
        assertThat(SettlementDate.isValidIsin("us0378331005")).isFalse();
    }

    @Test
    void usSharesAreTPlusOneAndSkipThanksgiving() {
        // Wednesday 25 November 2026; Thursday 26 is Thanksgiving
        assertThat(SettlementDate.settlementDate("US0378331005", LocalDate.of(2026, 11, 25)))
                .isEqualTo(LocalDate.of(2026, 11, 27));
        // Before 28 May 2024, US trades settled T+2
        assertThat(SettlementDate.rule("US0378331005", LocalDate.of(2024, 5, 24)).days()).isEqualTo(2);
    }

    @Test
    void euroSharesAreTPlusTwoUntilOctober2027() {
        // Thursday 24 December 2026: 25 December is a TARGET holiday, then the weekend
        assertThat(SettlementDate.settlementDate("FR0000120271", LocalDate.of(2026, 12, 24)))
                .isEqualTo(LocalDate.of(2026, 12, 29));
        // From Monday 11 October 2027: T+1
        assertThat(SettlementDate.settlementDate("FR0000120271", LocalDate.of(2027, 10, 11)))
                .isEqualTo(LocalDate.of(2027, 10, 12));
    }

    @Test
    void invalidIsinIsRejected() {
        assertThatThrownBy(() -> SettlementDate.rule("FR0000120272", LocalDate.of(2026, 1, 5)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
