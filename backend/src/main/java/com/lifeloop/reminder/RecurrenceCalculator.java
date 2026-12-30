package com.lifeloop.reminder;

import com.lifeloop.enums.ReminderRecurrence;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Month;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.springframework.stereotype.Component;

/**
 * Timezone-aware recurrence calculation strategy.
 * Preserves anchor day-of-month for monthly/yearly schedules (e.g., Jan 31 -> Feb 28/29 -> Mar 31,
 * Feb 29 -> Feb 28 in non-leap years) and resolves DST safely via ZonedDateTime.
 */
@Component
public class RecurrenceCalculator {

    public static final String DEFAULT_TIMEZONE = "Asia/Kolkata";
    public static final ZoneId DEFAULT_ZONE = ZoneId.of(DEFAULT_TIMEZONE);

    public ZoneId resolveZone(String timezone) {
        if (timezone == null || timezone.isBlank()) {
            return DEFAULT_ZONE;
        }
        try {
            return ZoneId.of(timezone.trim());
        } catch (DateTimeException ignored) {
            return DEFAULT_ZONE;
        }
    }

    public String normalizeTimezone(String timezone) {
        return resolveZone(timezone).getId();
    }

    public Instant toInstant(LocalDate date, LocalTime time, String timezone) {
        ZoneId zone = resolveZone(timezone);
        LocalTime safeTime = time != null ? time : LocalTime.of(9, 0);
        return ZonedDateTime.of(date, safeTime, zone).toInstant();
    }

    /**
     * Calculates the next scheduled date strictly after {@code afterDate} anchored to {@code startDate}.
     * Returns null when recurrence is ONCE or when the next date exceeds {@code endDate}.
     */
    public LocalDate nextDateAfter(
            LocalDate startDate,
            LocalDate afterDate,
            LocalDate endDate,
            ReminderRecurrence recurrence,
            int interval
    ) {
        if (recurrence == null || recurrence == ReminderRecurrence.ONCE) {
            return null;
        }
        int safeInterval = Math.max(1, interval);
        LocalDate candidate = startDate;
        int guard = 0;
        while (!candidate.isAfter(afterDate) && guard < 10_000) {
            guard++;
            candidate = stepFromStart(startDate, recurrence, safeInterval, guard);
        }
        if (guard >= 10_000) {
            return null;
        }
        if (endDate != null && candidate.isAfter(endDate)) {
            return null;
        }
        return candidate;
    }

    /**
     * Computes the Nth occurrence date (step >= 0) relative to {@code startDate},
     * preventing drift on month-end (e.g., 31st) and leap-year (Feb 29) schedules.
     */
    public LocalDate stepFromStart(LocalDate startDate, ReminderRecurrence recurrence, int interval, int step) {
        long offset = (long) Math.max(1, interval) * step;
        return switch (recurrence) {
            case ONCE -> startDate;
            case DAILY, CUSTOM_DAYS -> startDate.plusDays(offset);
            case WEEKLY -> startDate.plusWeeks(offset);
            case MONTHLY -> {
                YearMonth ym = YearMonth.from(startDate).plusMonths(offset);
                int day = Math.min(startDate.getDayOfMonth(), ym.lengthOfMonth());
                yield ym.atDay(day);
            }
            case YEARLY -> {
                int targetYear = startDate.getYear() + Math.toIntExact(offset);
                int day = startDate.getDayOfMonth();
                if (startDate.getMonth() == Month.FEBRUARY && day == 29 && !Year.isLeap(targetYear)) {
                    day = 28;
                }
                yield LocalDate.of(targetYear, startDate.getMonth(), day);
            }
        };
    }

    /**
     * Determines the first scheduled date on or after {@code startDate}.
     * Returns null if {@code endDate} is strictly before {@code startDate}.
     */
    public LocalDate initialScheduledDate(LocalDate startDate, LocalDate endDate) {
        if (endDate != null && startDate.isAfter(endDate)) {
            return null;
        }
        return startDate;
    }
}
