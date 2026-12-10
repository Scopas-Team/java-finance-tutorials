package fr.scopas.tutorials.estr;

import com.opengamma.strata.basics.ReferenceData;
import com.opengamma.strata.basics.date.DayCounts;
import com.opengamma.strata.basics.date.HolidayCalendar;
import com.opengamma.strata.basics.index.OvernightIndex;
import com.opengamma.strata.basics.index.OvernightIndices;
import com.opengamma.strata.collect.timeseries.LocalDateDoubleTimeSeries;
import com.opengamma.strata.market.curve.ConstantCurve;
import com.opengamma.strata.market.curve.Curves;
import com.opengamma.strata.pricer.impl.rate.ForwardOvernightCompoundedRateComputationFn;
import com.opengamma.strata.pricer.rate.ImmutableRatesProvider;
import com.opengamma.strata.pricer.rate.RatesProvider;
import com.opengamma.strata.product.rate.OvernightCompoundedRateComputation;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Map;

/**
 * The same compounded €STR with OpenGamma Strata (Apache 2.0): its €STR index (EUR-ESTR: ACT/360, TARGET calendar,
 * published the next business day), its TARGET holiday calendar and its overnight compounding pricer.
 * <p>
 * Strata 2.12 compounds in arrears, with an optional rate cut-off (the last rates repeated), as used for swaps.
 * It has no lookback or observation shift, the conventions of loans and floating rate notes: {@link #withLookback}
 * builds the lookback from Strata's TARGET calendar and day count instead.
 * <p>
 * Compared with the plain-JDK {@link CompoundedEstr} on the ECB fixings of November-December 2026: the same rate to
 * about 1e-12 % (Strata computes in double, the plain version in 34-digit BigDecimal), so the same 5-decimal result,
 * which is what the ECB publishes. The only real difference is a period starting on a weekend or holiday:
 * Strata starts on the next TARGET day, the plain version applies the previous day's rate (see the test).
 */
public final class StrataCompoundedEstr {

    private static final OvernightIndex ESTR = OvernightIndices.EUR_ESTR;
    private static final ReferenceData REF_DATA = ReferenceData.standard();

    private StrataCompoundedEstr() {
    }

    /** Published €STR fixings (in percent, as the ECB publishes them) as a Strata time series (decimals). */
    public static LocalDateDoubleTimeSeries timeSeries(Map<LocalDate, BigDecimal> fixingsPercent) {
        var builder = LocalDateDoubleTimeSeries.builder();
        fixingsPercent.forEach((date, rate) -> builder.put(date, rate.doubleValue() / 100));
        return builder.build();
    }

    /**
     * Compounded in arrears between start and end, in percent rounded to 5 decimals like the ECB.
     * Every fixing is in the past, so the valuation date is set after the end of the period and the forward curve
     * Strata requires is a flat placeholder that is never read.
     */
    public static BigDecimal inArrears(LocalDateDoubleTimeSeries fixings, LocalDate start, LocalDate end) {
        RatesProvider rates = ImmutableRatesProvider.builder(end.plusDays(7))
                .overnightIndexCurve(ESTR, ConstantCurve.of(Curves.zeroRates("EUR-ESTR", DayCounts.ACT_360), 0d), fixings)
                .build();
        OvernightCompoundedRateComputation computation = OvernightCompoundedRateComputation.of(ESTR, start, end, REF_DATA);
        double rate = ForwardOvernightCompoundedRateComputationFn.DEFAULT.rate(computation, start, end, rates);
        return BigDecimal.valueOf(rate * 100).setScale(5, RoundingMode.HALF_UP);
    }

    /**
     * Compounded with a lookback of p TARGET days: each TARGET day of the interest period takes the rate published
     * for the TARGET day p days earlier, weighted by the calendar days of the interest period.
     */
    public static BigDecimal withLookback(LocalDateDoubleTimeSeries fixings, LocalDate start, LocalDate end, int lookback) {
        HolidayCalendar target = REF_DATA.getValue(ESTR.getFixingCalendar());
        double product = 1;
        LocalDate day = target.previousOrSame(start);
        LocalDate accrualStart = start;
        while (accrualStart.isBefore(end)) {
            LocalDate next = target.next(day);
            LocalDate accrualEnd = next.isAfter(end) ? end : next;
            LocalDate observed = target.shift(day, -lookback);
            double rate = fixings.get(observed).orElseThrow(() -> new IllegalArgumentException("no fixing for " + observed));
            product *= 1 + rate * ESTR.getDayCount().yearFraction(accrualStart, accrualEnd);
            accrualStart = accrualEnd;
            day = next;
        }
        double compounded = (product - 1) / ESTR.getDayCount().yearFraction(start, end);
        return BigDecimal.valueOf(compounded * 100).setScale(5, RoundingMode.HALF_UP);
    }
}
