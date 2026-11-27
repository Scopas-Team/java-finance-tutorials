package fr.scopas.tutorials.loan;

import static org.assertj.core.api.Assertions.assertThat;

import fr.scopas.tutorials.loan.LoanSchedule.Line;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class LoanScheduleTest {

    private static final BigDecimal CAPITAL = new BigDecimal("200000");

    @Test
    void monthlyPayment() {
        // 200 000 € at 3.5 % over 20 years
        assertThat(LoanSchedule.monthlyPayment(CAPITAL, new BigDecimal("3.5"), 240)).isEqualByComparingTo("1159.92");
        // Zero rate: capital / months
        assertThat(LoanSchedule.monthlyPayment(new BigDecimal("12000"), BigDecimal.ZERO, 120)).isEqualByComparingTo("100.00");
    }

    @Test
    void scheduleEndsAtZeroAndRepaysTheCapital() {
        List<Line> lines = LoanSchedule.schedule(CAPITAL, new BigDecimal("3.5"), 240, new BigDecimal("0.30"));
        assertThat(lines).hasSize(240);
        assertThat(lines.getLast().balance()).isEqualByComparingTo("0");
        BigDecimal repaid = lines.stream().map(Line::principal).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(repaid).isEqualByComparingTo(CAPITAL);
        // First month: interest = 200 000 × 3.5 % / 12
        assertThat(lines.getFirst().interest()).isEqualByComparingTo("583.33");
        // Insurance at 0.30 % of the initial capital: 50 € every month
        assertThat(lines.getFirst().insurance()).isEqualByComparingTo("50.00");
        assertThat(lines.getLast().insurance()).isEqualByComparingTo("50.00");
        // The last payment differs from the others by a few cents of rounding at most
        assertThat(lines.getLast().payment().subtract(lines.getFirst().payment()).abs()).isLessThan(new BigDecimal("1"));
    }

    @Test
    void totalCost() {
        List<Line> lines = LoanSchedule.schedule(CAPITAL, new BigDecimal("3.5"), 240, new BigDecimal("0.30"));
        BigDecimal interest = lines.stream().map(Line::interest).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(LoanSchedule.totalCost(lines)).isEqualByComparingTo(interest.add(new BigDecimal("12000")));
    }
}
