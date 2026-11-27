package fr.scopas.tutorials.money;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Locale;
import javax.money.MonetaryAmount;
import javax.money.format.MonetaryAmountFormat;
import javax.money.format.MonetaryFormats;
import org.javamoney.moneta.Money;

/** The examples of the tutorial, printed to the console. */
public final class MoneyExamples {

    private MoneyExamples() {
    }

    public static void main(String[] args) {
        // 1. double cannot represent 0.1 exactly
        System.out.println("0.1 + 0.2 = " + (0.1 + 0.2));

        // 2. Creating a BigDecimal
        System.out.println("new BigDecimal(0.1)    = " + new BigDecimal(0.1));
        System.out.println("new BigDecimal(\"0.1\")  = " + new BigDecimal("0.1"));
        System.out.println("BigDecimal.valueOf(0.1) = " + BigDecimal.valueOf(0.1));

        // 3. Rounding
        BigDecimal interest = new BigDecimal("1234.565");
        System.out.println("HALF_UP   " + interest.setScale(2, RoundingMode.HALF_UP));
        System.out.println("HALF_EVEN " + interest.setScale(2, RoundingMode.HALF_EVEN));
        System.out.println("100 / 3   " + new BigDecimal("100").divide(new BigDecimal("3"), MathContext.DECIMAL128));

        // 4. Comparing
        System.out.println("2.0 equals 2.00: " + new BigDecimal("2.0").equals(new BigDecimal("2.00")));
        System.out.println("2.0 compareTo 2.00: " + new BigDecimal("2.0").compareTo(new BigDecimal("2.00")));

        // 6. Splitting
        System.out.println("100.00 EUR / 3 = " + Allocation.split(new BigDecimal("100.00"), 3, Currency.getInstance("EUR")));

        // 7. JSR 354
        MonetaryAmount total = Money.of(new BigDecimal("1234.56"), "EUR").add(Money.of(new BigDecimal("10"), "EUR"));
        MonetaryAmountFormat format = MonetaryFormats.getAmountFormat(Locale.FRANCE);
        System.out.println("JSR 354: " + total + " -> " + format.format(total));
    }
}
