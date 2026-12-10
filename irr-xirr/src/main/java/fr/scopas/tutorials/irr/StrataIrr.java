package fr.scopas.tutorials.irr;

import com.opengamma.strata.basics.date.DayCounts;
import com.opengamma.strata.math.impl.rootfinding.BracketRoot;
import com.opengamma.strata.math.impl.rootfinding.BrentSingleRootFinder;
import fr.scopas.tutorials.irr.Irr.CashFlow;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;

/**
 * The same XIRR with OpenGamma Strata (Apache 2.0) building blocks. Strata has no XIRR function, but it has:
 * <ul>
 *   <li>the ACT/365F day count ({@link DayCounts#ACT_365F}), the year fraction Excel's XIRR uses;</li>
 *   <li>a root bracketing helper and Brent's method (strata-math), which converges faster than bisection and
 *       does not diverge like Newton's method.</li>
 * </ul>
 * Compared with the plain-JDK {@link Irr} on Excel's XIRR example: the two rates differ by about 1e-14, and both
 * differ from Excel's published 0.373362535 by 1.5e-9, because Excel stops iterating at a 1e-8 tolerance. Brent
 * lands closer to the root (present value 7e-13, against 6e-11 for bisection), but on this example a call took
 * about 110 microseconds, against 30 for the plain version ({@code Function<Double, Double>} boxes every value).
 */
public final class StrataIrr {

    private StrataIrr() {
    }

    /** Discount factor at an annually compounded rate: (1 + r)^-t, with t the ACT/365F year fraction. */
    public static double discountFactor(double rate, LocalDate from, LocalDate to) {
        return Math.pow(1 + rate, -DayCounts.ACT_365F.yearFraction(from, to));
    }

    public static double xnpv(double rate, List<CashFlow> flows) {
        LocalDate first = flows.get(0).date();
        double sum = 0;
        for (CashFlow f : flows) {
            sum += f.amount() * discountFactor(rate, first, f.date());
        }
        return sum;
    }

    /** Brackets the root starting from [0 %, 10 %], then solves with Brent's method to 1e-12. */
    public static double xirr(List<CashFlow> flows) {
        Function<Double, Double> npv = r -> xnpv(r, flows);
        double[] bracket = new BracketRoot().getBracketedPoints(npv, 0, 0.1, -0.9999, 10_000);
        return new BrentSingleRootFinder(1e-12).getRoot(npv, bracket[0], bracket[1]);
    }
}
