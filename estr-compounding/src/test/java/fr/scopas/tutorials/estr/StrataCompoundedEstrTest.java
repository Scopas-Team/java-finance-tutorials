package fr.scopas.tutorials.estr;

import static org.assertj.core.api.Assertions.assertThat;

import com.opengamma.strata.collect.timeseries.LocalDateDoubleTimeSeries;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** The Strata version must give the same rates as the plain-JDK version, and as the ECB. */
class StrataCompoundedEstrTest {

    static final LocalDateDoubleTimeSeries FIXINGS = StrataCompoundedEstr.timeSeries(CompoundedEstrTest.ecbFixings());

    @Test
    void matchesTheEcbOneMonthCompoundedAverage() {
        LocalDate start = LocalDate.of(2026, 11, 10), end = LocalDate.of(2026, 12, 10);
        assertThat(StrataCompoundedEstr.inArrears(FIXINGS, start, end)).isEqualByComparingTo("2.44514");
    }

    @Test
    void inArrearsMatchesThePlainVersion() {
        LocalDate[][] periods = {
            {LocalDate.of(2026, 11, 10), LocalDate.of(2026, 12, 10)},
            {LocalDate.of(2026, 11, 13), LocalDate.of(2026, 11, 17)},   // over a weekend
            {LocalDate.of(2026, 11, 20), LocalDate.of(2026, 12, 4)},
        };
        for (LocalDate[] p : periods) {
            assertThat(StrataCompoundedEstr.inArrears(FIXINGS, p[0], p[1]))
                    .as("%s to %s", p[0], p[1])
                    .isEqualByComparingTo(CompoundedEstr.compounded(CompoundedEstrTest.ecbFixings(), p[0], p[1], 0));
        }
    }

    @Test
    void lookbackMatchesThePlainVersion() {
        LocalDate start = LocalDate.of(2026, 11, 16), end = LocalDate.of(2026, 12, 10);
        for (int lookback = 0; lookback <= 5; lookback++) {
            assertThat(StrataCompoundedEstr.withLookback(FIXINGS, start, end, lookback))
                    .as("lookback %d", lookback)
                    .isEqualByComparingTo(CompoundedEstr.compounded(CompoundedEstrTest.ecbFixings(), start, end, lookback));
        }
    }

    /**
     * The one real difference: a period starting on a weekend. Strata moves the start to the next TARGET day
     * (Monday 16 November) and compounds Monday's rate over 1 day: 2.44000 %. The plain version keeps the 2 calendar
     * days and applies Friday's rate to Sunday, as the rate published for Friday runs until Monday: 2.43858 %.
     * Swaps never start on a weekend (their dates are business-day adjusted), so Strata does not need the case;
     * a loan contract that allows it says which rate applies.
     */
    @Test
    void periodStartingOnASundayIsTheOnlyDifference() {
        LocalDate sunday = LocalDate.of(2026, 11, 15), tuesday = LocalDate.of(2026, 11, 17);
        assertThat(StrataCompoundedEstr.inArrears(FIXINGS, sunday, tuesday)).isEqualByComparingTo("2.44000");
        assertThat(CompoundedEstr.compounded(CompoundedEstrTest.ecbFixings(), sunday, tuesday, 0)).isEqualByComparingTo("2.43858");
    }
}
