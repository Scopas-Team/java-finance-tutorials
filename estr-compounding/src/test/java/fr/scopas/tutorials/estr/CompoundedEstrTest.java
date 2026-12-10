package fr.scopas.tutorials.estr;

import static org.assertj.core.api.Assertions.assertThat;

import fr.scopas.tutorials.estr.CompoundedEstr.DailyRate;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

class CompoundedEstrTest {

    /** €STR published by the ECB (series EST.B.EU000A2X2A25.WT), 9 November to 9 December 2026. */
    static NavigableMap<LocalDate, BigDecimal> ecbFixings() {
        String[] data = {
            "2026-11-09 2.442", "2026-11-10 2.442", "2026-11-11 2.439", "2026-11-12 2.443", "2026-11-13 2.437",
            "2026-11-16 2.440", "2026-11-17 2.441", "2026-11-18 2.442", "2026-11-19 2.441", "2026-11-20 2.444",
            "2026-11-23 2.443", "2026-11-24 2.444", "2026-11-25 2.444", "2026-11-26 2.445", "2026-11-27 2.443",
            "2026-11-30 2.445", "2026-12-01 2.444", "2026-12-02 2.444", "2026-12-03 2.445", "2026-12-04 2.445",
            "2026-12-07 2.445", "2026-12-08 2.446", "2026-12-09 2.444"};
        NavigableMap<LocalDate, BigDecimal> fixings = new TreeMap<>();
        for (String line : data) {
            String[] parts = line.split(" ");
            fixings.put(LocalDate.parse(parts[0]), new BigDecimal(parts[1]));
        }
        return fixings;
    }

    @Test
    void matchesTheEcbOneMonthCompoundedAverage() {
        // The ECB published 2.44514 % as the 1-month compounded €STR average on 10 December 2026
        LocalDate start = LocalDate.of(2026, 11, 10), end = LocalDate.of(2026, 12, 10);
        assertThat(CompoundedEstr.compounded(ecbFixings(), start, end, 0)).isEqualByComparingTo("2.44514");
        List<DailyRate> rates = CompoundedEstr.dailyRates(ecbFixings(), start, end, 0);
        assertThat(CompoundedEstr.interest(new BigDecimal("10000000"), rates)).isEqualByComparingTo("20376.16");
        // discounting the end amount (notional + interest) with the discount factor gives back the notional
        BigDecimal df = CompoundedEstr.discountFactor(rates);
        assertThat(new BigDecimal("10020376.16").multiply(df).setScale(2, java.math.RoundingMode.HALF_UP)).isEqualByComparingTo("10000000.00");
        assertThat(df).isLessThan(BigDecimal.ONE);
    }

    @Test
    void weekendCountsThreeDays() {
        BigDecimal rate = CompoundedEstr.compounded(
                List.of(new DailyRate(new BigDecimal("2.445"), 3), new DailyRate(new BigDecimal("2.446"), 1)), 4);
        assertThat(rate).isEqualByComparingTo("2.44537");
    }

    @Test
    void lookbackTakesEarlierRates() {
        NavigableMap<LocalDate, BigDecimal> f = ecbFixings();
        // Friday 13 to Tuesday 17 November, 1-day lookback: Thursday's rate for 3 days, then Friday's for 1 day
        List<DailyRate> rates = CompoundedEstr.dailyRates(f, LocalDate.of(2026, 11, 13), LocalDate.of(2026, 11, 17), 1);
        assertThat(rates).containsExactly(
                new DailyRate(new BigDecimal("2.443"), 3), new DailyRate(new BigDecimal("2.437"), 1));
    }

    @Test
    void startOnASundayUsesFridaysRate() {
        List<DailyRate> rates = CompoundedEstr.dailyRates(ecbFixings(), LocalDate.of(2026, 11, 15), LocalDate.of(2026, 11, 17), 0);
        assertThat(rates).containsExactly(
                new DailyRate(new BigDecimal("2.437"), 1), new DailyRate(new BigDecimal("2.440"), 1));
    }
}
