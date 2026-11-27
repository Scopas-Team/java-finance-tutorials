package fr.scopas.tutorials.vthreads;

import java.util.function.Supplier;

/** A correlation id carried down the call stack with a ScopedValue (final in Java 25, JEP 506). */
public final class Correlation {

    static final ScopedValue<String> CORRELATION_ID = ScopedValue.newInstance();

    private Correlation() {
    }

    public static <T> T withId(String correlationId, Supplier<T> work) {
        return ScopedValue.where(CORRELATION_ID, correlationId).call(work::get);
    }

    /** Anywhere further down the call stack, without passing it as a parameter. */
    public static String current() {
        return CORRELATION_ID.isBound() ? CORRELATION_ID.get() : "none";
    }
}
