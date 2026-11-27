package fr.scopas.tutorials.money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;

/** Splits an amount into equal parts without losing a cent. */
public final class Allocation {

    private Allocation() {
    }

    /**
     * Splits a positive amount into equal parts; the parts always add up to the total.
     * The remainder is handed out one smallest unit (one cent for the euro) at a time, to the first parts.
     */
    public static List<BigDecimal> split(BigDecimal total, int parts, Currency currency) {
        if (total.signum() < 0) {
            throw new IllegalArgumentException("total must be positive or zero: " + total);
        }
        if (parts <= 0) {
            throw new IllegalArgumentException("parts must be positive: " + parts);
        }
        int scale = currency.getDefaultFractionDigits();
        BigDecimal unit = BigDecimal.ONE.movePointLeft(scale);              // 0.01 for the euro
        BigDecimal base = total.divide(BigDecimal.valueOf(parts), scale, RoundingMode.DOWN);
        BigDecimal rest = total.subtract(base.multiply(BigDecimal.valueOf(parts)));
        int extraUnits = rest.divide(unit).intValueExact();                 // cents left over
        List<BigDecimal> result = new ArrayList<>(parts);
        for (int i = 0; i < parts; i++) {
            result.add(i < extraUnits ? base.add(unit) : base);
        }
        return result;
    }
}
