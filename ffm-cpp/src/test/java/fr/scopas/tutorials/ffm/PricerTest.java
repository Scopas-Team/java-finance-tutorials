package fr.scopas.tutorials.ffm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Needs the native library (see README.md); skipped when it has not been built. */
class PricerTest {

    @BeforeAll
    static void libraryBuilt() {
        String lib = System.getProperty("pricer.library", "");
        assumeTrue(Files.exists(Path.of(lib)), "native library not built: " + lib);
    }

    @Test
    void blackScholesCall() {
        // The textbook case: S = K = 100, 20% volatility, 5% rate, 1 year
        assertThat(Pricer.callPrice(100, 100, 0.20, 0.05, 1.0)).isCloseTo(10.4506, within(1e-4));
    }

    @Test
    void cppExceptionBecomesAnErrorCode() {
        assertThatThrownBy(() -> Pricer.callPrice(100, 100, -0.20, 0.05, 1.0))
                .isInstanceOf(Pricer.PricingException.class)
                .hasMessageContaining("code 1");
    }

    @Test
    void arraysArePassedThroughNativeMemory() {
        double[] times = {1.0, 2.0};
        double[] rates = {0.02, 0.03};
        assertThat(Pricer.discountFactor(times, rates, 1.5)).isCloseTo(Math.exp(-0.025 * 1.5), within(1e-15));
    }
}
