package com.lifeloop.events;

import com.lifeloop.enums.EventCategory;
import com.lifeloop.enums.EventRecurrence;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

public class ImportantDayDtos {

    public record ImportantDayRequest(
            @NotBlank(message = "Event title is required.")
            @Size(max = 180, message = "Title must be at most 180 characters.")
            String title,

            @Size(max = 1000, message = "Description must be at most 1000 characters.")
            String description,

            @NotNull(message = "Event date is required.")
            LocalDate eventDate,

            LocalTime eventTime,

            @NotNull(message = "Event category is required.")
            EventCategory category,

            EventRecurrence recurrenceType,

            @Min(value = 0, message = "Reminder offset cannot be negative.")
            @Max(value = 365, message = "Reminder offset cannot exceed 365 days.")
            Integer reminderOffsetDays
    ) {}

    public record ImportantDayResponse(
            Long id,
            String title,
            String description,
            LocalDate eventDate,
            LocalTime eventTime,
            EventCategory category,
            String categoryLabel,
            EventRecurrence recurrenceType,
            Integer reminderOffsetDays,
            LocalDate nextOccurrenceDate,
            long daysUntil,
            LocalDate reminderTargetDate,
            boolean today,
            boolean past,
            Instant createdAt,
            Instant updatedAt
    ) {}
}
