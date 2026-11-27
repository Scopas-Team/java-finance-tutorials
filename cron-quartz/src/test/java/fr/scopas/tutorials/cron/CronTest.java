package fr.scopas.tutorials.cron;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class CronTest {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    @Test
    void unixToQuartz() {
        assertThat(Cron.unixToQuartz("30 18 * * 1-5")).isEqualTo("0 30 18 ? * MON-FRI");
        assertThat(Cron.unixToQuartz("0 2 1 * *")).isEqualTo("0 0 2 1 * ?");
        assertThat(Cron.unixToQuartz("0 6 * * 0,6")).isEqualTo("0 0 6 ? * SUN,SAT");
        assertThatThrownBy(() -> Cron.unixToQuartz("0 6 1 * 1")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void endOfDayBatchSkipsTheWeekend() throws Exception {
        // Friday 27 November 2026, 19:00 in Paris: the next weekday run at 18:30 is Monday
        ZonedDateTime friday = ZonedDateTime.of(2026, 11, 27, 19, 0, 0, 0, PARIS);
        List<ZonedDateTime> runs = Cron.nextRuns("0 30 18 ? * MON-FRI", friday, 2);
        assertThat(runs).containsExactly(
                ZonedDateTime.of(2026, 11, 30, 18, 30, 0, 0, PARIS),
                ZonedDateTime.of(2026, 12, 1, 18, 30, 0, 0, PARIS));
    }

    @Test
    void lastBusinessDayOfTheMonth() throws Exception {
        // "LW": last weekday of the month, a Quartz-only feature (month-end batches)
        ZonedDateTime from = ZonedDateTime.of(2026, 1, 1, 0, 0, 0, 0, PARIS);
        List<ZonedDateTime> runs = Cron.nextRuns("0 0 22 LW * ?", from, 2);
        assertThat(runs).containsExactly(
                ZonedDateTime.of(2026, 1, 30, 22, 0, 0, 0, PARIS),  // Saturday 31 → Friday 30
                ZonedDateTime.of(2026, 2, 27, 22, 0, 0, 0, PARIS)); // Saturday 28 → Friday 27
    }

    @Test
    void daylightSavingTime() throws Exception {
        // 02:30 does not exist in Paris on Sunday 29 March 2026: Quartz skips that day
        ZonedDateTime from = ZonedDateTime.of(2026, 3, 28, 12, 0, 0, 0, PARIS);
        List<ZonedDateTime> runs = Cron.nextRuns("0 30 2 * * ?", from, 1);
        assertThat(runs.getFirst().toLocalDate()).isNotEqualTo(java.time.LocalDate.of(2026, 3, 29));
    }
}
