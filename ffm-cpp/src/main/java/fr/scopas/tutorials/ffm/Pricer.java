package fr.scopas.tutorials.ffm;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;

/**
 * Java side of the C++ pricer, with the Foreign Function and Memory API (final since Java 22).
 * The library path comes from the system property pricer.library.
 */
public final class Pricer {

    /** Loaded on first use only, so that the class can be referenced without the library. */
    private static final class Native {
        static final Linker LINKER = Linker.nativeLinker();
        static final SymbolLookup LIB =
                SymbolLookup.libraryLookup(Path.of(System.getProperty("pricer.library", "lib/libpricer.so")), Arena.global());

        static final MethodHandle CALL_PRICE = LINKER.downcallHandle(
                LIB.find("call_price").orElseThrow(),
                FunctionDescriptor.of(JAVA_INT, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, ADDRESS));

        static final MethodHandle DISCOUNT = LINKER.downcallHandle(
                LIB.find("discount_factor").orElseThrow(),
                FunctionDescriptor.of(JAVA_DOUBLE, ADDRESS, ADDRESS, JAVA_INT, JAVA_DOUBLE));
    }

    private Pricer() {
    }

    public static double callPrice(double spot, double strike, double vol, double rate, double maturity) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment price = arena.allocate(JAVA_DOUBLE);      // slot for the result
            int code = (int) Native.CALL_PRICE.invokeExact(spot, strike, vol, rate, maturity, price);
            if (code != 0) {
                throw new PricingException("call_price failed, code " + code);
            }
            return price.get(JAVA_DOUBLE, 0);
        } catch (PricingException e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException("native call failed", t);
        }
    }

    public static double discountFactor(double[] times, double[] rates, double t) {
        if (times.length != rates.length) {
            throw new IllegalArgumentException("times and rates must have the same length");
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment ts = arena.allocateFrom(JAVA_DOUBLE, times);   // copied into native memory
            MemorySegment rs = arena.allocateFrom(JAVA_DOUBLE, rates);
            double df = (double) Native.DISCOUNT.invokeExact(ts, rs, times.length, t);
            if (df < 0) {
                throw new PricingException("discount_factor failed");
            }
            return df;
        } catch (PricingException e) {
            throw e;
        } catch (Throwable t2) {
            throw new IllegalStateException("native call failed", t2);
        }
    }

    public static final class PricingException extends RuntimeException {
        public PricingException(String message) {
            super(message);
        }
    }
}
