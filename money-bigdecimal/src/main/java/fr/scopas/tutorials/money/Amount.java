package fr.scopas.tutorials.money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Objects;

/**
 * A minimal money type without dependencies: a value and its currency, always at the currency's scale.
 * Use it when you would rather not depend on JSR 354.
 */
public record Amount(BigDecimal value, Currency currency) {

    public Amount {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(currency, "currency");
        value = value.setScale(currency.getDefaultFractionDigits(), RoundingMode.UNNECESSARY);
    }

    public static Amount of(String value, String currencyCode) {
        return new Amount(new BigDecimal(value), Currency.getInstance(currencyCode));
    }

    public Amount plus(Amount other) {
        if (!currency.equals(other.currency)) {
            throw new IllegalArgumentException("currency mismatch: " + currency + " and " + other.currency);
        }
        return new Amount(value.add(other.value), currency);
    }
}
