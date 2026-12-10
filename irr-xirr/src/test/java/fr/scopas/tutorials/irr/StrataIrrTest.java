package fr.scopas.tutorials.irr;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import fr.scopas.tutorials.irr.Irr.CashFlow;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The Strata version must give the same rates and discount factors as the plain-JDK version. */
class StrataIrrTest {

    static final List<CashFlow> EXCEL_EXAMPLE = List.of(
            new CashFlow(LocalDate.of(2008, 1, 1), -10_000),
            new CashFlow(LocalDate.of(2008, 3, 1), 2_750),
            new CashFlow(LocalDate.of(2008, 10, 30), 4_250),
            new CashFlow(LocalDate.of(2009, 2, 15), 3_250),
            new CashFlow(LocalDate.of(2009, 4, 1), 2_750));

    @Test
    void excelXirrExample() {
        assertThat(StrataIrr.xirr(EXCEL_EXAMPLE)).isCloseTo(0.373362535, within(1e-8));
    }

    @Test
    void sameAsThePlainVersion() {
        List<CashFlow> bond = List.of(   // bought at 97, 4 % yearly coupon, repaid at 100 after 3 years
                new CashFlow(LocalDate.of(2026, 12, 10), -97),
                new CashFlow(LocalDate.of(2027, 12, 10), 4),
                new CashFlow(LocalDate.of(2028, 12, 11), 4),
                new CashFlow(LocalDate.of(2029, 12, 10), 104));
        for (List<CashFlow> flows : List.of(EXCEL_EXAMPLE, bond)) {
            assertThat(StrataIrr.xirr(flows)).isCloseTo(Irr.xirr(flows), within(1e-10));
        }
    }

    @Test
    void sameDiscountFactors() {
        LocalDate first = EXCEL_EXAMPLE.get(0).date();
        for (CashFlow f : EXCEL_EXAMPLE) {
            double years = java.time.temporal.ChronoUnit.DAYS.between(first, f.date()) / 365.0;
            assertThat(StrataIrr.discountFactor(0.05, first, f.date())).isCloseTo(Irr.discountFactor(0.05, years), within(1e-15));
        }
    }
}
