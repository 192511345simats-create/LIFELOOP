package com.lifeloop.ai;

import com.lifeloop.enums.DocumentCategory;
import com.lifeloop.enums.EventCategory;
import com.lifeloop.enums.EventRecurrence;
import com.lifeloop.enums.FinancialRecordType;
import com.lifeloop.enums.NoteCategory;
import com.lifeloop.enums.ReminderCategory;
import com.lifeloop.enums.ReminderRecurrence;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

public class AssistantDtos {

    public record AssistantMessageRequest(
            @Size(max = 2000, message = "Message is too long (maximum 2000 characters).")
            String message,

            @Size(max = 20, message = "Invalid language code.")
            String preferredLanguage,

            @Size(max = 20, message = "Invalid source value.")
            String source
    ) {}

    public record PendingAction(
            String actionType,
            String module,
            String title,
            String content,
            NoteCategory category,
            String route,
            String summary,
            // Optional Money Management confirmation fields
            FinancialRecordType recordType,
            String personName,
            BigDecimal amount,
            LocalDate transactionDate,
            LocalDate expectedRepaymentDate,
            Long financialRecordId,
            // Optional Important Days confirmation fields
            EventCategory eventCategory,
            LocalDate eventDate,
            LocalTime eventTime,
            EventRecurrence eventRecurrence,
            Integer reminderOffsetDays,
            // Optional Reminder Engine confirmation fields
            ReminderCategory reminderCategory,
            ReminderRecurrence reminderRecurrence,
            Integer reminderInterval,
            LocalDate reminderStartDate,
            LocalDate reminderEndDate,
            LocalTime reminderDueTime,
            String reminderTimezone,
            Boolean reminderFollowUpEnabled,
            // Optional Secure Documents upload preparation fields
            String documentDisplayName,
            DocumentCategory documentCategory
    ) {
        public PendingAction(
                String actionType,
                String module,
                String title,
                String content,
                NoteCategory category,
                String route,
                String summary,
                FinancialRecordType recordType,
                String personName,
                BigDecimal amount,
                LocalDate transactionDate,
                LocalDate expectedRepaymentDate,
                Long financialRecordId,
                EventCategory eventCategory,
                LocalDate eventDate,
                LocalTime eventTime,
                EventRecurrence eventRecurrence,
                Integer reminderOffsetDays,
                ReminderCategory reminderCategory,
                ReminderRecurrence reminderRecurrence,
                Integer reminderInterval,
                LocalDate reminderStartDate,
                LocalDate reminderEndDate,
                LocalTime reminderDueTime,
                String reminderTimezone,
                Boolean reminderFollowUpEnabled
        ) {
            this(actionType, module, title, content, category, route, summary,
                    recordType, personName, amount, transactionDate, expectedRepaymentDate, financialRecordId,
                    eventCategory, eventDate, eventTime, eventRecurrence, reminderOffsetDays,
                    reminderCategory, reminderRecurrence, reminderInterval, reminderStartDate,
                    reminderEndDate, reminderDueTime, reminderTimezone, reminderFollowUpEnabled,
                    null, null);
        }

        public PendingAction(
                String actionType,
                String module,
                String title,
                String content,
                NoteCategory category,
                String route,
                String summary
        ) {
            this(actionType, module, title, content, category, route, summary,
                    null, null, null, null, null, null,
                    null, null, null, null, null,
                    null, null, null, null, null, null, null, null);
        }

        public PendingAction(
                String actionType,
                String module,
                String title,
                String content,
                NoteCategory category,
                String route,
                String summary,
                FinancialRecordType recordType,
                String personName,
                BigDecimal amount,
                LocalDate transactionDate,
                LocalDate expectedRepaymentDate,
                Long financialRecordId
        ) {
            this(actionType, module, title, content, category, route, summary,
                    recordType, personName, amount, transactionDate, expectedRepaymentDate, financialRecordId,
                    null, null, null, null, null,
                    null, null, null, null, null, null, null, null);
        }

        public PendingAction(
                String actionType,
                String module,
                String title,
                String content,
                NoteCategory category,
                String route,
                String summary,
                FinancialRecordType recordType,
                String personName,
                BigDecimal amount,
                LocalDate transactionDate,
                LocalDate expectedRepaymentDate,
                Long financialRecordId,
                EventCategory eventCategory,
                LocalDate eventDate,
                LocalTime eventTime,
                EventRecurrence eventRecurrence,
                Integer reminderOffsetDays
        ) {
            this(actionType, module, title, content, category, route, summary,
                    recordType, personName, amount, transactionDate, expectedRepaymentDate, financialRecordId,
                    eventCategory, eventDate, eventTime, eventRecurrence, reminderOffsetDays,
                    null, null, null, null, null, null, null, null);
        }
    }

    public record MemoryMatch(
            Long id,
            String title,
            String snippet,
            NoteCategory category
    ) {}

    public record AssistantMessageResponse(
            String reply,
            String spokenReply,
            String detectedLanguage,
            String intent,
            String module,
            String route,
            boolean moduleReady,
            boolean sensitive,
            boolean requiresConfirmation,
            PendingAction pendingAction,
            List<MemoryMatch> matches,
            String providerUsed,
            boolean degradedMode,
            String providerNotice,
            String missingSlot,
            Map<String, String> extractedEntities
    ) {
        public AssistantMessageResponse(
                String reply,
                String spokenReply,
                String detectedLanguage,
                String intent,
                String module,
                String route,
                boolean moduleReady,
                boolean sensitive,
                boolean requiresConfirmation,
                PendingAction pendingAction,
                List<MemoryMatch> matches
        ) {
            this(reply, spokenReply, detectedLanguage, intent, module, route,
                    moduleReady, sensitive, requiresConfirmation, pendingAction, matches,
                    "local", false, null, null, Map.of());
        }

        public AssistantMessageResponse withProviderMeta(String providerUsed, boolean degradedMode, String providerNotice) {
            return new AssistantMessageResponse(
                    reply, spokenReply, detectedLanguage, intent, module, route,
                    moduleReady, sensitive, requiresConfirmation, pendingAction, matches,
                    providerUsed, degradedMode, providerNotice, missingSlot, extractedEntities
            );
        }
    }

    public record AssistantConfirmRequest(
            @NotBlank(message = "Action type is required.")
            @Size(max = 40, message = "Invalid action type.")
            String actionType,

            @Size(max = 200, message = "Title must be at most 200 characters.")
            String title,

            @Size(max = 20000, message = "Content is too long.")
            String content,

            NoteCategory category,

            FinancialRecordType recordType,

            @Size(max = 120, message = "Person name is too long.")
            String personName,

            @DecimalMin(value = "0.01", message = "Amount must be greater than zero.")
            @Digits(integer = 17, fraction = 2, message = "Amount can have up to 2 decimal places.")
            BigDecimal amount,

            LocalDate transactionDate,

            LocalDate expectedRepaymentDate,

            Long financialRecordId,

            EventCategory eventCategory,

            LocalDate eventDate,

            LocalTime eventTime,

            EventRecurrence eventRecurrence,

            @Min(value = 0, message = "Reminder offset cannot be negative.")
            @Max(value = 365, message = "Reminder offset cannot exceed 365 days.")
            Integer reminderOffsetDays,

            ReminderCategory reminderCategory,

            ReminderRecurrence reminderRecurrence,

            @Min(value = 1, message = "Reminder interval must be at least 1.")
            @Max(value = 3650, message = "Reminder interval is too large.")
            Integer reminderInterval,

            LocalDate reminderStartDate,

            LocalDate reminderEndDate,

            LocalTime reminderDueTime,

            @Size(max = 64, message = "Invalid timezone.")
            String reminderTimezone,

            Boolean reminderFollowUpEnabled,

            @Size(max = 200, message = "Document name must be at most 200 characters.")
            String documentDisplayName,

            DocumentCategory documentCategory
    ) {}

    public record AssistantConfirmResponse(
            boolean executed,
            String message,
            String spokenMessage,
            Long createdResourceId,
            String route
    ) {}
}
