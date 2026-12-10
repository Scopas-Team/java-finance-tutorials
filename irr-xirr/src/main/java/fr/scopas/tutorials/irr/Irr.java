package fr.scopas.tutorials.irr;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

/**
 * Internal rate of return: the rate r at which sum(F_i x DF(t_i)) = 0, where DF(t) = (1 + r)^-t is the discount factor.
 * <ul>
 *   <li>{@link #irr(double...)}: regular periods, t_i = i (Excel IRR), a rate per period.</li>
 *   <li>{@link #xirr(List)}: dated flows, t_i = days since the first flow / 365 (Excel XIRR), an annual rate.</li>
 * </ul>
 * No closed formula: the root is bracketed, then found by bisection, which never diverges (Newton can).
 * Same method as the free calculator on https://scopas.fr/en/tools/xirr-calculator/.
 */
public final class Irr {

    public record CashFlow(LocalDate date, double amount) {
    }

    private static final double LOW = -0.9999;   // -99.99 %
    private static final double HIGH = 10_000;   // 1,000,000 %

    private Irr() {
    }

    /** Discount factor: what 1 unit received t years (or periods) from now is worth today at the given rate. */
    public static double discountFactor(double rate, double t) {
        return Math.pow(1 + rate, -t);
    }

    /** Net present value of flows at regular periods: the first flow is today. */
    public static double npv(double rate, double... flows) {
        double sum = 0;
        for (int i = 0; i < flows.length; i++) {
            sum += flows[i] * discountFactor(rate, i);
        }
        return sum;
    }

    /** Net present value of dated flows: years are days since the first flow / 365, as in Excel's XNPV. */
    public static double xnpv(double rate, List<CashFlow> flows) {
        LocalDate first = flows.get(0).date();
        double sum = 0;
        for (CashFlow f : flows) {
            double years = ChronoUnit.DAYS.between(first, f.date()) / 365.0;
            sum += f.amount() * discountFactor(rate, years);
        }
        return sum;
    }

    public static double irr(double... flows) {
        return root(r -> npv(r, flows));
    }

    public static double xirr(List<CashFlow> flows) {
        return root(r -> xnpv(r, flows));
    }

    /** The annual rate of a rate per period: (1 + r)^k - 1 for k periods a year. */
    public static double annualise(double ratePerPeriod, int periodsPerYear) {
        return Math.pow(1 + ratePerPeriod, periodsPerYear) - 1;
    }

    private static double root(DoubleUnaryOperator f) {
        // scan for the first sign change from the low end, so that a rate near zero is found first
        double lo = LOW, flo = f.applyAsDouble(lo);
        double hi = Double.NaN;
        for (double step = 0.01, x = LOW + step; x <= HIGH; x += step, step *= 1.05) {
            double fx = f.applyAsDouble(x);
            if (flo * fx <= 0) {
                hi = x;
                break;
            }
            lo = x;
            flo = fx;
        }
        if (Double.isNaN(hi)) {
            throw new IllegalArgumentException("no IRR: the present value never reaches zero");
        }
        for (int i = 0; i < 200 && hi - lo > 1e-13; i++) {
            double mid = (lo + hi) / 2;
            double fm = f.applyAsDouble(mid);
            if (flo * fm <= 0) {
                hi = mid;
            } else {
                lo = mid;
                flo = fm;
            }
        }
        return (lo + hi) / 2;
    }
}
