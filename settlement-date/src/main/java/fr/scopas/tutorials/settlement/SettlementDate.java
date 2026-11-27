package fr.scopas.tutorials.settlement;

import com.opengamma.strata.basics.ReferenceData;
import com.opengamma.strata.basics.date.HolidayCalendar;
import com.opengamma.strata.basics.date.HolidayCalendarId;
import com.opengamma.strata.basics.date.HolidayCalendarIds;
import java.time.LocalDate;
import java.util.Set;

/**
 * Settlement date of a securities trade from its ISIN: the ISIN prefix gives the market,
 * the market gives the settlement cycle (T+1, T+2) and the holiday calendar.
 * Same rules as the free tool on https://scopas.fr/dev/outil-date-de-valeur/.
 */
public final class SettlementDate {

    /** US, Canada and Mexico moved to T+1 for trades from 28 May 2024. */
    static final LocalDate AMERICAS_T1 = LocalDate.of(2024, 5, 28);
    /** EU, UK and Switzerland move to T+1 for trades from 11 October 2027. */
    static final LocalDate EUROPE_T1 = LocalDate.of(2027, 10, 11);

    private static final Set<String> AMERICAS = Set.of("US", "CA", "MX");

    public record Rule(String country, int days, HolidayCalendarId calendar) {
    }

    private SettlementDate() {
    }

    /** ISIN check digit (ISO 6166): letters become numbers (A = 10), then the Luhn algorithm. */
    public static boolean isValidIsin(String isin) {
        if (isin == null || !isin.matches("[A-Z]{2}[A-Z0-9]{9}[0-9]")) {
            return false;
        }
        StringBuilder digits = new StringBuilder();
        for (char c : isin.toCharArray()) {
            digits.append(Character.getNumericValue(c));
        }
        int sum = 0;
        boolean twice = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (twice) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            twice = !twice;
        }
        return sum % 10 == 0;
    }

    /** The settlement cycle and calendar for an ISIN traded on a given date. */
    public static Rule rule(String isin, LocalDate tradeDate) {
        if (!isValidIsin(isin)) {
            throw new IllegalArgumentException("Invalid ISIN: " + isin);
        }
        String country = isin.substring(0, 2);
        if (AMERICAS.contains(country)) {
            int days = tradeDate.isBefore(AMERICAS_T1) ? 2 : 1;
            HolidayCalendarId calendar = switch (country) {
                case "CA" -> HolidayCalendarIds.CATO;
                case "MX" -> HolidayCalendarIds.MXMC;
                default -> HolidayCalendarIds.NYSE;
            };
            return new Rule(country, days, calendar);
        }
        int days = tradeDate.isBefore(EUROPE_T1) ? 2 : 1;
        HolidayCalendarId calendar = switch (country) {
            case "GB" -> HolidayCalendarIds.GBLO;
            case "CH" -> HolidayCalendarIds.CHZU;
            // Euro securities (and XS Eurobonds) settle in central bank money on TARGET days
            default -> HolidayCalendarIds.EUTA;
        };
        return new Rule(country, days, calendar);
    }

    /** Trade date + n business days of the market calendar. */
    public static LocalDate settlementDate(String isin, LocalDate tradeDate) {
        Rule rule = rule(isin, tradeDate);
        HolidayCalendar calendar = rule.calendar().resolve(ReferenceData.standard());
        return calendar.shift(tradeDate, rule.days());
    }
}
