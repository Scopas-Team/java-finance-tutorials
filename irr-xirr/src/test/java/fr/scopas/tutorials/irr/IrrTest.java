package fr.scopas.tutorials.irr;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import fr.scopas.tutorials.irr.Irr.CashFlow;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class IrrTest {

    @Test
    void excelIrrExample() {
        // Excel's IRR documentation: -70,000 then 12,000 ... 26,000 gives 8.66 %
        assertThat(Irr.irr(-70_000, 12_000, 15_000, 18_000, 21_000, 26_000)).isCloseTo(0.086630948, within(1e-9));
    }

    @Test
    void excelXirrExample() {
        // Excel's XIRR documentation gives 0.373362535; Excel stops iterating at a 1e-8 tolerance (exact root 0.3733625335)
        double r = Irr.xirr(List.of(
                new CashFlow(LocalDate.of(2008, 1, 1), -10_000),
                new CashFlow(LocalDate.of(2008, 3, 1), 2_750),
                new CashFlow(LocalDate.of(2008, 10, 30), 4_250),
                new CashFlow(LocalDate.of(2009, 2, 15), 3_250),
                new CashFlow(LocalDate.of(2009, 4, 1), 2_750)));
        assertThat(r).isCloseTo(0.373362535, within(1e-8));
    }

    @Test
    void discountFactors() {
        assertThat(Irr.discountFactor(0.05, 0)).isEqualTo(1.0);
        assertThat(Irr.discountFactor(0.05, 1)).isCloseTo(1 / 1.05, within(1e-15));
        assertThat(Irr.discountFactor(0.05, 2)).isCloseTo(0.907029478, within(1e-9));
        // at the IRR, the flows times their discount factors add up to zero
        double[] flows = {-70_000, 12_000, 15_000, 18_000, 21_000, 26_000};
        double r = Irr.irr(flows);
        double sum = 0;
        for (int i = 0; i < flows.length; i++) {
            sum += flows[i] * Irr.discountFactor(r, i);
        }
        assertThat(sum).isCloseTo(0, within(1e-6));
    }

    @Test
    void monthlyToAnnual() {
        assertThat(Irr.annualise(0.01, 12)).isCloseTo(0.126825030, within(1e-9));
    }

    @Test
    void noSignChangeNoIrr() {
        assertThatThrownBy(() -> Irr.irr(1_000, 2_000)).isInstanceOf(IllegalArgumentException.class);
    }
}
