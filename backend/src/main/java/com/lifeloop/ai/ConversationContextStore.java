package com.lifeloop.ai;

import com.lifeloop.ai.AssistantDtos.PendingAction;
import com.lifeloop.enums.EventCategory;
import com.lifeloop.enums.EventRecurrence;
import com.lifeloop.enums.FinancialRecordType;
import com.lifeloop.enums.ReminderCategory;
import com.lifeloop.enums.ReminderRecurrence;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Per-user, TTL-expiring in-memory conversational context store supporting
 * multi-turn slot filling, natural follow-up confirmations, search clarification
 * selection, and preserved detected conversation language.
 *
 * Strictly keyed by authenticated userId so conversation state can NEVER leak
 * across users. Requires zero duplicate database tables.
 */
@Component
public class ConversationContextStore {

    private static final Duration DEFAULT_TTL = Duration.ofMinutes(10);

    private final Map<Long, UserConversationState> stateByUser = new ConcurrentHashMap<>();

    public UserConversationState getActive(Long userId) {
        if (userId == null) return null;
        UserConversationState state = stateByUser.get(userId);
        if (state == null) return null;
        if (state.expiresAt().isBefore(Instant.now())) {
            stateByUser.remove(userId, state);
            return null;
        }
        return state;
    }

    public void putSlotFilling(Long userId, SlotDraft draft) {
        if (userId == null || draft == null) return;
        stateByUser.put(userId, new UserConversationState(
                draft,
                null,
                List.of(),
                draft.language() != null ? draft.language() : "en-IN",
                Instant.now().plus(DEFAULT_TTL)
        ));
    }

    public void putPendingConfirmation(Long userId, PendingAction pendingAction, String language) {
        if (userId == null || pendingAction == null) return;
        stateByUser.put(userId, new UserConversationState(
                null,
                pendingAction,
                List.of(),
                language != null ? language : "en-IN",
                Instant.now().plus(DEFAULT_TTL)
        ));
    }

    public void putClarification(Long userId, List<ClarificationOption> options, String language) {
        putClarification(userId, options, language, DEFAULT_TTL);
    }

    public void putClarification(Long userId, List<ClarificationOption> options, String language, Duration ttl) {
        if (userId == null || options == null || options.isEmpty()) return;
        Duration effectiveTtl = ttl != null ? ttl : DEFAULT_TTL;
        stateByUser.put(userId, new UserConversationState(
                null,
                null,
                List.copyOf(options),
                language != null ? language : "en-IN",
                Instant.now().plus(effectiveTtl)
        ));
    }

    public void clear(Long userId) {
        if (userId != null) {
            stateByUser.remove(userId);
        }
    }

    public record UserConversationState(
            SlotDraft slotDraft,
            PendingAction pendingConfirmation,
            List<ClarificationOption> clarificationOptions,
            String language,
            Instant expiresAt
    ) {
        public boolean hasSlotDraft() {
            return slotDraft != null;
        }

        public boolean hasPendingConfirmation() {
            return pendingConfirmation != null;
        }

        public boolean hasClarificationOptions() {
            return clarificationOptions != null && !clarificationOptions.isEmpty();
        }
    }

    /**
     * Sanitized reference to a search hit presented during SEARCH_CLARIFICATION.
     * Never stores passwords, vault records, decrypted file bytes, OCR text, or PRIVATE note bodies.
     */
    public record ClarificationOption(
            String module,
            String route,
            Long recordId,
            String title,
            String summaryLine,
            LocalDate date,
            BigDecimal amount,
            String category,
            boolean sensitive
    ) {}

    public record SlotDraft(
            String intent,
            String missingSlot,
            String originalMessage,
            String title,
            String personName,
            BigDecimal amount,
            FinancialRecordType financialType,
            LocalDate date,
            LocalTime time,
            EventCategory eventCategory,
            EventRecurrence eventRecurrence,
            Integer reminderOffsetDays,
            ReminderCategory reminderCategory,
            ReminderRecurrence reminderRecurrence,
            Integer reminderInterval,
            String language
    ) {
        public SlotDraft(
                String intent,
                String missingSlot,
                String originalMessage,
                String title,
                String personName,
                BigDecimal amount,
                FinancialRecordType financialType,
                LocalDate date,
                LocalTime time,
                EventCategory eventCategory,
                EventRecurrence eventRecurrence,
                Integer reminderOffsetDays,
                ReminderCategory reminderCategory,
                ReminderRecurrence reminderRecurrence,
                Integer reminderInterval
        ) {
            this(intent, missingSlot, originalMessage, title, personName, amount, financialType,
                    date, time, eventCategory, eventRecurrence, reminderOffsetDays,
                    reminderCategory, reminderRecurrence, reminderInterval, "en-IN");
        }
    }
}
