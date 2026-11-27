package fr.scopas.tutorials.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.List;
import javax.money.MonetaryAmount;
import javax.money.MonetaryException;
import org.javamoney.moneta.Money;
import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void doubleIsNotExact() {
        assertThat(0.1 + 0.2).isNotEqualTo(0.3);
        assertThat(new BigDecimal(0.1)).isNotEqualByComparingTo("0.1");
        assertThat(new BigDecimal("0.1")).isEqualByComparingTo("0.1");
        assertThat(BigDecimal.valueOf(0.1)).isEqualByComparingTo("0.1");
        assertThat(BigDecimal.valueOf(1234, 2)).isEqualByComparingTo("12.34");
    }

    @Test
    void roundingModes() {
        BigDecimal interest = new BigDecimal("1234.565");
        assertThat(interest.setScale(2, RoundingMode.HALF_UP)).isEqualTo(new BigDecimal("1234.57"));
        assertThat(interest.setScale(2, RoundingMode.HALF_EVEN)).isEqualTo(new BigDecimal("1234.56"));
        assertThat(interest.setScale(2, RoundingMode.DOWN)).isEqualTo(new BigDecimal("1234.56"));
    }

    @Test
    void divisionNeedsARoundingRule() {
        BigDecimal hundred = new BigDecimal("100");
        assertThatThrownBy(() -> hundred.divide(new BigDecimal("3"))).isInstanceOf(ArithmeticException.class);
        assertThat(hundred.divide(new BigDecimal("3"), 2, RoundingMode.HALF_EVEN)).isEqualTo(new BigDecimal("33.33"));
        assertThat(hundred.divide(new BigDecimal("3"), MathContext.DECIMAL128).precision()).isEqualTo(34);
    }

    @Test
    void compareToIgnoresScaleButEqualsDoesNot() {
        assertThat(new BigDecimal("2.0").equals(new BigDecimal("2.00"))).isFalse();
        assertThat(new BigDecimal("2.0").compareTo(new BigDecimal("2.00"))).isZero();
    }

    @Test
    void currenciesHaveDifferentScales() {
        assertThat(Currency.getInstance("EUR").getDefaultFractionDigits()).isEqualTo(2);
        assertThat(Currency.getInstance("JPY").getDefaultFractionDigits()).isZero();
        assertThat(Currency.getInstance("KWD").getDefaultFractionDigits()).isEqualTo(3);
    }

    @Test
    void splitKeepsEveryCent() {
        List<BigDecimal> parts = Allocation.split(new BigDecimal("100.00"), 3, Currency.getInstance("EUR"));
        assertThat(parts).containsExactly(new BigDecimal("33.34"), new BigDecimal("33.33"), new BigDecimal("33.33"));
        assertThat(parts.stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("100.00");
    }

    @Test
    void splitInYen() {
        List<BigDecimal> parts = Allocation.split(new BigDecimal("1000"), 3, Currency.getInstance("JPY"));
        assertThat(parts).containsExactly(new BigDecimal("334"), new BigDecimal("333"), new BigDecimal("333"));
    }

    @Test
    void moneyRefusesMixedCurrencies() {
        MonetaryAmount total = Money.of(new BigDecimal("1234.56"), "EUR").add(Money.of(new BigDecimal("10"), "EUR"));
        assertThat(total.getNumber().numberValue(BigDecimal.class)).isEqualByComparingTo("1244.56");
        assertThatThrownBy(() -> Money.of(new BigDecimal("1234.56"), "EUR").add(Money.of(5, "USD")))
                .isInstanceOf(MonetaryException.class);
    }

    @Test
    void amountRecordKeepsCurrencyScale() {
        assertThat(Amount.of("10.5", "EUR").value()).isEqualTo(new BigDecimal("10.50"));
        assertThatThrownBy(() -> Amount.of("10.50", "EUR").plus(Amount.of("1", "USD")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void modelResultBecomesAnAmountOnce() {
        double modelPremium = 2.675;
        assertThat(new BigDecimal(modelPremium).setScale(2, RoundingMode.HALF_UP)).isEqualTo(new BigDecimal("2.67"));
        assertThat(BigDecimal.valueOf(modelPremium).setScale(2, RoundingMode.HALF_UP)).isEqualTo(new BigDecimal("2.68"));
    }
}
