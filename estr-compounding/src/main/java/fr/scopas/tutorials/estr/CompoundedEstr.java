package fr.scopas.tutorials.estr;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;

/**
 * Compounded €STR in arrears: (prod(1 + r_i x n_i / 360) - 1) x 360 / d.
 * r_i is the €STR of TARGET day i, n_i the calendar days it applies for (3 over a weekend), d the days of the period.
 * With a lookback of p days, each day of the interest period takes the rate published p TARGET days earlier.
 * Same method as the free calculator on https://scopas.fr/en/tools/compounded-estr-calculator/,
 * and as the ECB's compounded €STR averages.
 */
public final class CompoundedEstr {

    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal BASE = BigDecimal.valueOf(36_000); // 360 days x 100 (rates in percent)

    /** A rate in percent and the number of calendar days it applies for. */
    public record DailyRate(BigDecimal ratePercent, int days) {
    }

    private CompoundedEstr() {
    }

    /** prod(1 + r_i x n_i / 360), unrounded. */
    public static BigDecimal factor(List<DailyRate> rates) {
        BigDecimal product = BigDecimal.ONE;
        for (DailyRate r : rates) {
            product = product.multiply(BigDecimal.ONE.add(r.ratePercent().multiply(BigDecimal.valueOf(r.days())).divide(BASE, MC)), MC);
        }
        return product;
    }

    /** Discount factor over the period: 1 / prod(1 + r_i x n_i / 360), what 1 euro paid at the end is worth at the start. */
    public static BigDecimal discountFactor(List<DailyRate> rates) {
        return BigDecimal.ONE.divide(factor(rates), MC);
    }

    /** The compounded rate in percent, rounded to 5 decimals like the ECB. */
    public static BigDecimal compounded(List<DailyRate> rates, int periodDays) {
        return factor(rates).subtract(BigDecimal.ONE)
                .multiply(BASE)
                .divide(BigDecimal.valueOf(periodDays), MC)
                .setScale(5, RoundingMode.HALF_UP);
    }

    /** Interest on a notional: notional x (factor - 1), from the unrounded factor, rounded to the cent. */
    public static BigDecimal interest(BigDecimal notional, List<DailyRate> rates) {
        return notional.multiply(factor(rates).subtract(BigDecimal.ONE)).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * The daily rates of an interest period from published fixings (one entry per TARGET day).
     * A start on a weekend or holiday takes the rate of the previous TARGET day; the last day's rate runs to {@code end}.
     */
    public static List<DailyRate> dailyRates(NavigableMap<LocalDate, BigDecimal> fixings, LocalDate start, LocalDate end, int lookback) {
        if (!start.isBefore(end)) {
            throw new IllegalArgumentException("start must be before end");
        }
        List<LocalDate> days = new ArrayList<>(fixings.keySet());
        List<DailyRate> rates = new ArrayList<>();
        LocalDate d = start;
        while (d.isBefore(end)) {
            LocalDate fixing = fixings.floorKey(d);
            int index = fixing == null ? -1 : days.indexOf(fixing) - lookback;
            if (index < 0) {
                throw new IllegalArgumentException("no fixing early enough for " + d);
            }
            LocalDate next = fixings.higherKey(d);
            if (next == null || next.isAfter(end)) {
                next = end;
            }
            rates.add(new DailyRate(fixings.get(days.get(index)), (int) ChronoUnit.DAYS.between(d, next)));
            d = next;
        }
        return rates;
    }

    public static BigDecimal compounded(NavigableMap<LocalDate, BigDecimal> fixings, LocalDate start, LocalDate end, int lookback) {
        return compounded(dailyRates(fixings, start, end, lookback), (int) ChronoUnit.DAYS.between(start, end));
    }

}
