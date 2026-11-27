package fr.scopas.tutorials.strata;

import com.opengamma.strata.basics.date.DayCount;
import com.opengamma.strata.basics.date.DayCounts;
import com.opengamma.strata.basics.schedule.Frequency;
import com.opengamma.strata.basics.schedule.PeriodicSchedule;
import com.opengamma.strata.basics.schedule.Schedule;
import com.opengamma.strata.basics.schedule.SchedulePeriod;
import com.opengamma.strata.basics.schedule.StubConvention;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

/** A semi-annual coupon schedule and the interest of each period. */
public final class CouponSchedule {

    private CouponSchedule() {
    }

    public static Schedule semiAnnual(LocalDate start, LocalDate end) {
        PeriodicSchedule definition = PeriodicSchedule.builder()
                .startDate(start)
                .endDate(end)
                .frequency(Frequency.P6M)
                .businessDayAdjustment(Calendars.MOD_FOLLOWING_TARGET)
                .stubConvention(StubConvention.SHORT_INITIAL)
                .build();
        return definition.createSchedule(Calendars.REF_DATA);
    }

    /** Interest of one period: notional × rate × year fraction, rounded to the cent once. */
    public static BigDecimal interest(BigDecimal notional, double rate, double yearFraction) {
        return notional.multiply(BigDecimal.valueOf(rate))
                .multiply(BigDecimal.valueOf(yearFraction))
                .setScale(2, RoundingMode.HALF_EVEN);
    }

    public static List<Double> yearFractions(Schedule schedule, DayCount dayCount) {
        return schedule.getPeriods().stream().map(p -> p.yearFraction(dayCount, schedule)).toList();
    }

    public static void main(String[] args) {
        Schedule schedule = semiAnnual(LocalDate.of(2026, 1, 15), LocalDate.of(2028, 1, 15));
        for (SchedulePeriod p : schedule.getPeriods()) {
            double fraction = p.yearFraction(DayCounts.THIRTY_E_360, schedule);
            System.out.printf("%s -> %s: %.5f%n", p.getStartDate(), p.getEndDate(), fraction);
        }
    }
}
