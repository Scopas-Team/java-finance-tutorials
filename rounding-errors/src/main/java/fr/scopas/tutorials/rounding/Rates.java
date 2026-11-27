package fr.scopas.tutorials.rounding;

import org.apache.commons.math3.analysis.UnivariateFunction;
import org.apache.commons.math3.analysis.solvers.BrentSolver;

/** Present value and internal rate of return of a series of yearly cash flows. */
public final class Rates {

    private Rates() {
    }

    /** Net present value of flows[t] received at the end of year t (flows[0] is today). */
    public static double netPresentValue(double[] flows, double rate) {
        double npv = 0.0;
        for (int t = 0; t < flows.length; t++) {
            npv += flows[t] / StrictMath.pow(1.0 + rate, t);
        }
        return npv;
    }

    /** Internal rate of return: the rate at which the net present value is zero, between -99% and 100%. */
    public static double internalRateOfReturn(double[] flows) {
        UnivariateFunction npv = rate -> netPresentValue(flows, rate);
        return new BrentSolver(1e-10).solve(100, npv, -0.99, 1.0);
    }
}
