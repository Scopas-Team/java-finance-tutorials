package fr.scopas.tutorials.loan;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Amortisation schedule of a fixed-rate loan with constant monthly payments (French "prêt immobilier"),
 * with borrower insurance on the initial capital. Amounts are BigDecimal, rounded to the cent;
 * the last payment absorbs the rounding so the balance ends at exactly zero.
 * Same method as the free tool on https://scopas.fr/dev/outil-tableau-amortissement/.
 */
public final class LoanSchedule {

    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal TWELVE_HUNDRED = new BigDecimal("1200");

    public record Line(int month, BigDecimal payment, BigDecimal interest, BigDecimal principal,
                       BigDecimal insurance, BigDecimal balance) {
    }

    private LoanSchedule() {
    }

    /** Monthly payment, without insurance: C × r / (1 − (1 + r)^−n), r = annual rate / 12. */
    public static BigDecimal monthlyPayment(BigDecimal capital, BigDecimal annualRatePercent, int months) {
        if (annualRatePercent.signum() == 0) {
            return capital.divide(BigDecimal.valueOf(months), 2, RoundingMode.HALF_UP);
        }
        BigDecimal r = annualRatePercent.divide(TWELVE_HUNDRED, MC);
        BigDecimal growth = BigDecimal.ONE.add(r).pow(months, MC);           // (1 + r)^n
        BigDecimal factor = r.multiply(growth, MC).divide(growth.subtract(BigDecimal.ONE), MC);
        return capital.multiply(factor, MC).setScale(2, RoundingMode.HALF_UP);
    }

    /** Insurance on the initial capital: the same amount every month. */
    public static BigDecimal monthlyInsurance(BigDecimal capital, BigDecimal insuranceRatePercent) {
        return capital.multiply(insuranceRatePercent).divide(TWELVE_HUNDRED, 2, RoundingMode.HALF_UP);
    }

    public static List<Line> schedule(BigDecimal capital, BigDecimal annualRatePercent, int months,
                                      BigDecimal insuranceRatePercent) {
        BigDecimal payment = monthlyPayment(capital, annualRatePercent, months);
        BigDecimal insurance = monthlyInsurance(capital, insuranceRatePercent);
        BigDecimal r = annualRatePercent.divide(TWELVE_HUNDRED, MC);
        BigDecimal balance = capital;
        List<Line> lines = new ArrayList<>(months);
        for (int month = 1; month <= months; month++) {
            BigDecimal interest = balance.multiply(r).setScale(2, RoundingMode.HALF_UP);
            BigDecimal principal = month == months ? balance : payment.subtract(interest);
            BigDecimal paid = month == months ? principal.add(interest) : payment;
            balance = balance.subtract(principal);
            lines.add(new Line(month, paid, interest, principal, insurance, balance));
        }
        return lines;
    }

    /** Total cost of credit: all interest plus all insurance. */
    public static BigDecimal totalCost(List<Line> lines) {
        return lines.stream().map(l -> l.interest().add(l.insurance())).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
