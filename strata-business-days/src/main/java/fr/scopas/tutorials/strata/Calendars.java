package fr.scopas.tutorials.strata;

import com.opengamma.strata.basics.ReferenceData;
import com.opengamma.strata.basics.date.BusinessDayAdjustment;
import com.opengamma.strata.basics.date.BusinessDayConventions;
import com.opengamma.strata.basics.date.DaysAdjustment;
import com.opengamma.strata.basics.date.HolidayCalendarId;
import com.opengamma.strata.basics.date.HolidayCalendarIds;
import java.time.DayOfWeek;
import java.time.LocalDate;

/** Business days and settlement dates with OpenGamma Strata. */
public final class Calendars {

    public static final ReferenceData REF_DATA = ReferenceData.standard();

    /** Modified following on the TARGET calendar. */
    public static final BusinessDayAdjustment MOD_FOLLOWING_TARGET =
            BusinessDayAdjustment.of(BusinessDayConventions.MODIFIED_FOLLOWING, HolidayCalendarIds.EUTA);

    private Calendars() {
    }

    /** The naive version the tutorial starts from: weekends only, no holidays. Do not use it. */
    public static LocalDate naivePlusBusinessDays(LocalDate date, int days) {
        while (days > 0) {
            date = date.plusDays(1);
            DayOfWeek d = date.getDayOfWeek();
            if (d != DayOfWeek.SATURDAY && d != DayOfWeek.SUNDAY) {
                days--;
            }
        }
        return date;
    }

    /** Value date of a euro trade: two TARGET business days after the trade date. */
    public static LocalDate spotEur(LocalDate tradeDate) {
        return DaysAdjustment.ofBusinessDays(2, HolidayCalendarIds.EUTA).adjust(tradeDate, REF_DATA);
    }

    /** Value date of a EUR/USD FX trade: two days that are business days in both TARGET and New York. */
    public static LocalDate spotEurUsd(LocalDate tradeDate) {
        HolidayCalendarId eurUsd = HolidayCalendarIds.EUTA.combinedWith(HolidayCalendarIds.USNY);
        return DaysAdjustment.ofBusinessDays(2, eurUsd).adjust(tradeDate, REF_DATA);
    }
}
