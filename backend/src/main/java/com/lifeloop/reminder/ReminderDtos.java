package com.lifeloop.reminder;

import com.lifeloop.enums.OccurrenceStatus;
import com.lifeloop.enums.ReminderCategory;
import com.lifeloop.enums.ReminderRecurrence;
import com.lifeloop.enums.ReminderStatus;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public class ReminderDtos {

    public record ReminderRequest(
            @NotBlank(message = "Reminder title is required.")
            @Size(max = 180, message = "Title must be at most 180 characters.")
            String title,

            @Size(max = 1000, message = "Message must be at most 1000 characters.")
            String message,

            ReminderCategory category,

            @NotNull(message = "Recurrence type is required.")
            ReminderRecurrence recurrenceType,

            @Min(value = 1, message = "Recurrence interval must be at least 1.")
            @Max(value = 3650, message = "Recurrence interval is too large.")
            Integer recurrenceInterval,

            @NotNull(message = "Start date is required.")
            LocalDate startDate,

            LocalDate endDate,

            LocalTime dueTime,

            @Size(max = 64, message = "Invalid timezone.")
            String timezone,

            Boolean followUpEnabled,

            @Min(value = 5, message = "Follow-up interval must be at least 5 minutes.")
            @Max(value = 1440, message = "Follow-up interval cannot exceed 24 hours (1440 minutes).")
            Integer followUpIntervalMinutes,

            @Min(value = 0, message = "Max follow-up attempts cannot be negative.")
            @Max(value = 10, message = "Max follow-up attempts cannot exceed 10.")
            Integer maxFollowUpAttempts
    ) {}

    public record SnoozeRequest(
            @Min(value = 5, message = "Snooze duration must be at least 5 minutes.")
            @Max(value = 43200, message = "Snooze duration cannot exceed 30 days.")
            Integer minutes,

            Instant snoozeUntil,

            @Size(max = 500, message = "Note must be at most 500 characters.")
            String notes
    ) {}

    public record CompleteRequest(
            @Size(max = 500, message = "Note must be at most 500 characters.")
            String notes
    ) {}

    public record FollowUpResponseRequest(
            @NotNull(message = "Completion flag is required.")
            Boolean completed,

            Instant rescheduleTo,

            @Size(max = 500, message = "Note must be at most 500 characters.")
            String notes
    ) {}

    public record ReminderResponse(
            Long id,
            String title,
            String message,
            ReminderCategory category,
            String categoryLabel,
            Long linkedImportantDayId,
            ReminderRecurrence recurrenceType,
            String recurrenceLabel,
            int recurrenceInterval,
            LocalDate startDate,
            LocalDate endDate,
            LocalTime dueTime,
            String timezone,
            ReminderStatus status,
            boolean followUpEnabled,
            int followUpIntervalMinutes,
            int maxFollowUpAttempts,
            Instant nextDueAt,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record OccurrenceResponse(
            Long id,
            Long reminderId,
            String title,
            String message,
            ReminderCategory category,
            String categoryLabel,
            ReminderRecurrence recurrenceType,
            int recurrenceInterval,
            String timezone,
            ReminderStatus reminderStatus,
            LocalDate scheduledDate,
            Instant scheduledFor,
            Instant effectiveDueAt,
            OccurrenceStatus status,
            int followUpCount,
            int maxFollowUpAttempts,
            boolean followUpEnabled,
            Instant nextFollowUpAt,
            Instant lastNotifiedAt,
            Instant completedAt,
            Instant snoozedUntil,
            String notes,
            boolean overdue,
            boolean dueToday
    ) {}

    public record ReminderDashboardResponse(
            List<OccurrenceResponse> overdue,
            List<OccurrenceResponse> today,
            List<OccurrenceResponse> upcoming,
            List<OccurrenceResponse> followUps,
            int activeScheduleCount
    ) {}
}
