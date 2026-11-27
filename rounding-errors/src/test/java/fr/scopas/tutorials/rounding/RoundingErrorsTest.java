package fr.scopas.tutorials.rounding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.stream.IntStream;
import org.apache.commons.math3.stat.descriptive.DescriptiveStatistics;
import org.apache.commons.math3.util.MathArrays;
import org.apache.commons.math3.util.Precision;
import org.junit.jupiter.api.Test;

/** Each test checks one statement of the tutorial. */
class RoundingErrorsTest {

    @Test
    void doublesAreBinaryApproximations() {
        assertThat(new BigDecimal(2.675)).isEqualByComparingTo("2.67499999999999982236431605997495353221893310546875");
        assertThat(Math.ulp(1.0)).isEqualTo(2.220446049250313E-16);
        assertThat(Math.ulp(1_000_000.0)).isEqualTo(1.1641532182693481E-10);
        assertThat(Math.ulp(1e12)).isGreaterThan(1e-4);   // more than a hundredth of a cent on a trillion
    }

    @Test
    void roundingADoubleTheWrongWay() {
        double x = 1.005;
        assertThat(x * 100).isEqualTo(100.49999999999999);
        assertThat(Math.round(x * 100) / 100.0).isEqualTo(1.0);
        assertThat(new BigDecimal(x).setScale(2, RoundingMode.HALF_UP)).isEqualTo(new BigDecimal("1.00"));
        assertThat(BigDecimal.valueOf(x).setScale(2, RoundingMode.HALF_UP)).isEqualTo(new BigDecimal("1.01"));
        assertThat(Precision.round(x, 2)).isEqualTo(1.01);
    }

    @Test
    void errorsAccumulate() {
        double[] tenths = new double[10_000_000];
        Arrays.fill(tenths, 0.1);
        assertThat(Sums.naive(tenths)).isEqualTo(999999.9998389754);
        assertThat(Sums.kahan(tenths)).isEqualTo(1_000_000.0);
        assertThat(Sums.stream(tenths)).isEqualTo(1_000_000.0);
    }

    @Test
    void catastrophicCancellation() {
        double difference = (1.0 + 1e-15) - 1.0;
        assertThat(difference).isEqualTo(1.1102230246251565E-15);
        assertThat(Math.abs(difference - 1e-15) / 1e-15).isGreaterThan(0.11);
    }

    @Test
    void doubleRounding() {
        BigDecimal v = new BigDecimal("1.2345");
        assertThat(v.setScale(2, RoundingMode.HALF_UP)).isEqualTo(new BigDecimal("1.23"));
        assertThat(v.setScale(3, RoundingMode.HALF_UP).setScale(2, RoundingMode.HALF_UP)).isEqualTo(new BigDecimal("1.24"));
    }

    @Test
    void comparingWithATolerance() {
        assertThat(0.1 + 0.2 == 0.3).isFalse();
        assertThat(Precision.equals(0.1 + 0.2, 0.3, 1e-12)).isTrue();
        assertThat(Precision.equals(0.1 + 0.2, 0.3, 1)).isTrue();   // one ulp apart
        assertThat(Precision.compareTo(10.4506, 10.45060000001, 1e-9)).isZero();
        assertThat(0.1 + 0.2).isCloseTo(0.3, within(1e-12));
    }

    @Test
    void portfolioValueWithLinearCombination() {
        double[] quantities = {1_000_000, 250_000, -400_000};
        double[] prices = {101.25, 99.875, 100.5};
        assertThat(MathArrays.linearCombination(quantities, prices)).isEqualTo(86_018_750.0);
    }

    @Test
    void historicalValueAtRisk() {
        double[] losses = IntStream.rangeClosed(1, 100).asDoubleStream().toArray();
        DescriptiveStatistics stats = new DescriptiveStatistics(losses);
        assertThat(stats.getPercentile(99)).isCloseTo(99.99, within(1e-9));
    }

    @Test
    void internalRateOfReturn() {
        double[] bond = {-100, 10, 10, 110};   // bought at par, 10% coupon
        assertThat(Rates.internalRateOfReturn(bond)).isCloseTo(0.10, within(1e-9));
    }
}
