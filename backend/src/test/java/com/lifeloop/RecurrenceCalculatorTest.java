package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;

import com.lifeloop.enums.ReminderRecurrence;
import com.lifeloop.reminder.RecurrenceCalculator;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class RecurrenceCalculatorTest {

    private final RecurrenceCalculator calc = new RecurrenceCalculator();

    @Test
    void computesDailyWeeklyMonthlyYearlyAndCustomIntervals() {
        LocalDate start = LocalDate.of(2026, 1, 10);

        assertThat(calc.nextDateAfter(start, start, null, ReminderRecurrence.DAILY, 1))
                .isEqualTo(LocalDate.of(2026, 1, 11));
        assertThat(calc.nextDateAfter(start, start, null, ReminderRecurrence.WEEKLY, 2))
                .isEqualTo(LocalDate.of(2026, 1, 24));
        assertThat(calc.nextDateAfter(start, start, null, ReminderRecurrence.MONTHLY, 6))
                .isEqualTo(LocalDate.of(2026, 7, 10));
        assertThat(calc.nextDateAfter(start, start, null, ReminderRecurrence.YEARLY, 1))
                .isEqualTo(LocalDate.of(2027, 1, 10));
        assertThat(calc.nextDateAfter(start, start, null, ReminderRecurrence.CUSTOM_DAYS, 10))
                .isEqualTo(LocalDate.of(2026, 1, 20));
        assertThat(calc.nextDateAfter(start, start, null, ReminderRecurrence.ONCE, 1))
                .isNull();
    }

    @Test
    void preservesMonthEndAnchorWithoutDriftingTo28th() {
        LocalDate jan31 = LocalDate.of(2026, 1, 31);
        LocalDate feb = calc.nextDateAfter(jan31, jan31, null, ReminderRecurrence.MONTHLY, 1);
        LocalDate mar = calc.nextDateAfter(jan31, feb, null, ReminderRecurrence.MONTHLY, 1);
        LocalDate apr = calc.nextDateAfter(jan31, mar, null, ReminderRecurrence.MONTHLY, 1);

        assertThat(feb).isEqualTo(LocalDate.of(2026, 2, 28));
        assertThat(mar).isEqualTo(LocalDate.of(2026, 3, 31));
        assertThat(apr).isEqualTo(LocalDate.of(2026, 4, 30));
    }

    @Test
    void handlesLeapYearAndEndDateCutoff() {
        LocalDate leap = LocalDate.of(2024, 2, 29);
        assertThat(calc.nextDateAfter(leap, leap, null, ReminderRecurrence.YEARLY, 1))
                .isEqualTo(LocalDate.of(2025, 2, 28));
        assertThat(calc.nextDateAfter(leap, LocalDate.of(2027, 3, 1), null, ReminderRecurrence.YEARLY, 1))
                .isEqualTo(LocalDate.of(2028, 2, 29));

        // End date stops further scheduling
        assertThat(calc.nextDateAfter(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 5),
                ReminderRecurrence.WEEKLY,
                1
        )).isNull();
    }

    @Test
    void convertsDueTimesUsingTimezoneAndDst() {
        Instant istInstant = calc.toInstant(LocalDate.of(2026, 5, 5), LocalTime.of(9, 30), "Asia/Kolkata");
        assertThat(istInstant.atZone(ZoneId.of("UTC")).toLocalTime()).isEqualTo(LocalTime.of(4, 0));

        // Invalid timezone safely falls back to Asia/Kolkata
        assertThat(calc.normalizeTimezone("Invalid/Zone")).isEqualTo("Asia/Kolkata");

        // DST-aware zone conversion (summer EDT = UTC-4, winter EST = UTC-5)
        Instant summer = calc.toInstant(LocalDate.of(2026, 7, 1), LocalTime.of(9, 0), "America/New_York");
        Instant winter = calc.toInstant(LocalDate.of(2026, 1, 15), LocalTime.of(9, 0), "America/New_York");
        assertThat(summer.atZone(ZoneId.of("UTC")).toLocalTime()).isEqualTo(LocalTime.of(13, 0));
        assertThat(winter.atZone(ZoneId.of("UTC")).toLocalTime()).isEqualTo(LocalTime.of(14, 0));
    }
}
