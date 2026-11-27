package fr.scopas.tutorials.rounding;

import java.util.Arrays;

/** Naive and compensated summation of doubles. */
public final class Sums {

    private Sums() {
    }

    public static double naive(double[] values) {
        double sum = 0.0;
        for (double v : values) {
            sum += v;
        }
        return sum;
    }

    /** Compensated (Kahan) summation: keeps the low-order part lost on each addition. */
    public static double kahan(double[] values) {
        double sum = 0.0;
        double compensation = 0.0;
        for (double v : values) {
            double y = v - compensation;
            double t = sum + y;
            compensation = (t - sum) - y;
            sum = t;
        }
        return sum;
    }

    /** The JDK's DoubleStream.sum() also uses compensated summation. */
    public static double stream(double[] values) {
        return Arrays.stream(values).sum();
    }
}
