package fr.scopas.tutorials.cron;

import java.text.ParseException;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;
import org.quartz.CronExpression;

/**
 * Unix cron (5 fields, Sunday = 0) and Quartz cron (6 or 7 fields, seconds first, Sunday = 1, "?" required
 * in day-of-month or day-of-week): converting between them, and listing the next runs with Quartz itself.
 * Same rules as the free explainer on https://scopas.fr/dev/outil-cron-quartz/.
 */
public final class Cron {

    private static final String[] DAYS = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"};

    private Cron() {
    }

    /**
     * Converts a Unix expression ("30 18 * * 1-5") to Quartz ("0 30 18 ? * MON-FRI").
     * Day numbers become names, so the Sunday = 0 / Sunday = 1 trap disappears.
     * Unix runs a job when day-of-month OR day-of-week matches if both are set; Quartz cannot say that,
     * so that case is refused rather than silently changed.
     */
    public static String unixToQuartz(String unix) {
        String[] f = unix.trim().split("\\s+");
        if (f.length != 5) {
            throw new IllegalArgumentException("A Unix cron expression has 5 fields: " + unix);
        }
        String dom = f[2];
        String dow = f[4];
        if (!"*".equals(dom) && !"*".equals(dow)) {
            throw new IllegalArgumentException("Day of month and day of week both set: Quartz cannot express Unix's OR");
        }
        if ("*".equals(dow)) {
            dow = "?";
        } else {
            dom = "?";
            dow = dayNames(dow);
        }
        return String.join(" ", "0", f[0], f[1], dom, f[3], dow);
    }

    private static String dayNames(String field) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < field.length(); i++) {
            char c = field.charAt(i);
            boolean afterSlash = i > 0 && field.charAt(i - 1) == '/';
            if (Character.isDigit(c) && !afterSlash) {
                out.append(DAYS[(c - '0') % 7]); // 7 is Sunday too in most Unix crons
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** The next {@code count} runs after {@code from}, in the given time zone. */
    public static List<ZonedDateTime> nextRuns(String quartz, ZonedDateTime from, int count) throws ParseException {
        CronExpression cron = new CronExpression(quartz);
        ZoneId zone = from.getZone();
        cron.setTimeZone(TimeZone.getTimeZone(zone));
        List<ZonedDateTime> runs = new ArrayList<>(count);
        Date next = Date.from(from.toInstant());
        for (int i = 0; i < count; i++) {
            next = cron.getNextValidTimeAfter(next);
            if (next == null) {
                break;
            }
            runs.add(next.toInstant().atZone(zone));
        }
        return runs;
    }
}
