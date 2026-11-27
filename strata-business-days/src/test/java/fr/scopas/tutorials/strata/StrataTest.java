package fr.scopas.tutorials.strata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.opengamma.strata.basics.date.DayCounts;
import com.opengamma.strata.basics.date.HolidayCalendar;
import com.opengamma.strata.basics.date.HolidayCalendarIds;
import com.opengamma.strata.basics.schedule.Schedule;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** Each test checks a date or a figure given in the tutorial. */
class StrataTest {

    private static final HolidayCalendar TARGET = HolidayCalendarIds.EUTA.resolve(Calendars.REF_DATA);

    @Test
    void naiveVersionIgnoresHolidays() {
        // 25 and 26 December are TARGET holidays, but the naive version counts them
        assertThat(Calendars.naivePlusBusinessDays(LocalDate.of(2026, 12, 24), 2)).isEqualTo(LocalDate.of(2026, 12, 28));
        assertThat(Calendars.spotEur(LocalDate.of(2026, 12, 24))).isEqualTo(LocalDate.of(2026, 12, 29));
    }

    @Test
    void targetCalendar() {
        assertThat(TARGET.isHoliday(LocalDate.of(2026, 12, 25))).isTrue();
        assertThat(TARGET.isBusinessDay(LocalDate.of(2026, 12, 26))).isFalse();
        assertThat(TARGET.next(LocalDate.of(2026, 12, 24))).isEqualTo(LocalDate.of(2026, 12, 28));
        assertThat(TARGET.shift(LocalDate.of(2026, 12, 23), 2)).isEqualTo(LocalDate.of(2026, 12, 28));
    }

    @Test
    void fxSpotNeedsBothCalendars() {
        // Thanksgiving, Thursday 26 November 2026: New York is closed, TARGET is open
        assertThat(Calendars.spotEur(LocalDate.of(2026, 11, 25))).isEqualTo(LocalDate.of(2026, 11, 27));
        assertThat(Calendars.spotEurUsd(LocalDate.of(2026, 11, 25))).isEqualTo(LocalDate.of(2026, 11, 30));
    }

    @Test
    void modifiedFollowingStaysInTheMonth() {
        assertThat(Calendars.MOD_FOLLOWING_TARGET.adjust(LocalDate.of(2027, 1, 31), Calendars.REF_DATA))
                .isEqualTo(LocalDate.of(2027, 1, 29));
    }

    @Test
    void dayCounts() {
        LocalDate start = LocalDate.of(2026, 1, 15);
        LocalDate end = LocalDate.of(2026, 7, 15);
        assertThat(DayCounts.ACT_360.yearFraction(start, end)).isCloseTo(181 / 360.0, within(1e-12));
        assertThat(DayCounts.THIRTY_E_360.yearFraction(start, end)).isEqualTo(0.5);
        assertThat(DayCounts.ACT_365F.yearFraction(start, end)).isCloseTo(181 / 365.0, within(1e-12));
    }

    @Test
    void interestOnOneMillionAtThreePercent() {
        BigDecimal notional = new BigDecimal("1000000");
        LocalDate start = LocalDate.of(2026, 1, 15);
        LocalDate end = LocalDate.of(2026, 7, 15);
        assertThat(CouponSchedule.interest(notional, 0.03, DayCounts.ACT_360.yearFraction(start, end))).isEqualByComparingTo("15083.33");
        assertThat(CouponSchedule.interest(notional, 0.03, DayCounts.THIRTY_E_360.yearFraction(start, end))).isEqualByComparingTo("15000.00");
        assertThat(CouponSchedule.interest(notional, 0.03, DayCounts.ACT_365F.yearFraction(start, end))).isEqualByComparingTo("14876.71");
    }

    @Test
    void semiAnnualSchedule() {
        Schedule schedule = CouponSchedule.semiAnnual(LocalDate.of(2026, 1, 15), LocalDate.of(2028, 1, 15));
        assertThat(schedule.getPeriods()).hasSize(4);
        // 15 January 2028 is a Saturday: the last period ends on Monday 17th, so 182/360
        assertThat(CouponSchedule.yearFractions(schedule, DayCounts.THIRTY_E_360)).containsExactly(0.5, 0.5, 0.5, 182 / 360.0);
    }
}
