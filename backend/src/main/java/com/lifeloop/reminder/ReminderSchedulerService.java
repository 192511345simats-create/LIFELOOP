package com.lifeloop.reminder;

import com.lifeloop.entity.Reminder;
import com.lifeloop.entity.ReminderOccurrence;
import com.lifeloop.enums.NotificationType;
import com.lifeloop.enums.OccurrenceStatus;
import com.lifeloop.enums.ReminderRecurrence;
import com.lifeloop.enums.ReminderStatus;
import com.lifeloop.notification.NotificationService;
import com.lifeloop.repository.ReminderOccurrenceRepository;
import com.lifeloop.repository.ReminderRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Persistent Spring Boot scheduler backing the LIFELOOP Reminder Engine.
 *
 * Guarantees:
 * - Survives server restarts (all state lives in MySQL).
 * - Uses per-occurrence transactions + PESSIMISTIC_WRITE locks + unique notification dedupe_key
 *   to prevent duplicate delivery across restarts or concurrent sweeps.
 * - Handles missed occurrences after downtime gracefully (marks MISSED beyond grace window with one summary alert).
 * - Schedules the next recurring occurrence automatically when a due occurrence is processed.
 */
@Service
public class ReminderSchedulerService {

    private static final Logger log = LoggerFactory.getLogger(ReminderSchedulerService.class);

    private final ReminderRepository reminderRepository;
    private final ReminderOccurrenceRepository occurrenceRepository;
    private final ReminderServiceImpl reminderService;
    private final NotificationService notificationService;
    private final TransactionTemplate transactionTemplate;
    private final Duration missedGraceWindow;

    public ReminderSchedulerService(
            ReminderRepository reminderRepository,
            ReminderOccurrenceRepository occurrenceRepository,
            ReminderServiceImpl reminderService,
            NotificationService notificationService,
            PlatformTransactionManager transactionManager,
            @Value("${lifeloop.scheduler.missed-grace-hours:24}") long missedGraceHours
    ) {
        this.reminderRepository = reminderRepository;
        this.occurrenceRepository = occurrenceRepository;
        this.reminderService = reminderService;
        this.notificationService = notificationService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.missedGraceWindow = Duration.ofHours(Math.max(1, missedGraceHours));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverOnStartup() {
        try {
            int processed = processDueRemindersAt(Instant.now());
            if (processed > 0) {
                log.info("Startup recovery processed {} due/missed reminder item(s).", processed);
            }
        } catch (Exception ex) {
            log.warn("Startup reminder recovery encountered an error: {}", ex.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedDelayString = "${lifeloop.scheduler.poll-ms:60000}", initialDelayString = "${lifeloop.scheduler.initial-delay-ms:15000}")
    public void runScheduledSweep() {
        try {
            processDueRemindersAt(Instant.now());
        } catch (Exception ex) {
            log.warn("Reminder scheduler sweep failed: {}", ex.getClass().getSimpleName());
        }
    }

    /**
     * Executes a single deterministic scheduling sweep at {@code now}.
     * Exposed directly so integration tests can verify recurrence, restart recovery,
     * duplicate prevention, and follow-up limits without waiting on real-time timers.
     */
    public int processDueRemindersAt(Instant now) {
        int count = 0;

        // 1. Ensure active reminders with no pending occurrence get their next occurrence seeded
        List<Reminder> needing = reminderRepository.findActiveNeedingSchedule(ReminderStatus.ACTIVE, now.plus(365, ChronoUnit.DAYS));
        for (Reminder r : needing) {
            try {
                if (r.getNextDueAt() == null && r.getLastScheduledDate() == null) {
                    reminderService.ensureNextOccurrence(r, null);
                    reminderRepository.save(r);
                }
            } catch (Exception ex) {
                log.debug("Skipping schedule seed for reminder {}: {}", r.getId(), ex.getMessage());
            }
        }

        // 2. Process due PENDING / SNOOZED occurrences
        List<Long> dueIds = occurrenceRepository.findDueOccurrenceIds(now);
        for (Long id : dueIds) {
            Boolean done = transactionTemplate.execute(status -> doProcessSingleDueOccurrence(id, now));
            if (Boolean.TRUE.equals(done)) {
                count++;
            }
        }

        // 3. Process smart follow-ups for SENT / MISSED occurrences
        List<Long> followUpIds = occurrenceRepository.findFollowUpDueOccurrenceIds(now);
        for (Long id : followUpIds) {
            Boolean done = transactionTemplate.execute(status -> doProcessSingleFollowUp(id, now));
            if (Boolean.TRUE.equals(done)) {
                count++;
            }
        }

        return count;
    }

    public boolean processSingleDueOccurrence(Long occurrenceId, Instant now) {
        return Boolean.TRUE.equals(transactionTemplate.execute(status -> doProcessSingleDueOccurrence(occurrenceId, now)));
    }

    private boolean doProcessSingleDueOccurrence(Long occurrenceId, Instant now) {
        ReminderOccurrence occ = occurrenceRepository.findByIdForUpdate(occurrenceId).orElse(null);
        if (occ == null) return false;
        Reminder r = occ.getReminder();
        if (r.isDeleted() || r.getStatus() != ReminderStatus.ACTIVE) return false;
        if (occ.getStatus() != OccurrenceStatus.PENDING && occ.getStatus() != OccurrenceStatus.SNOOZED) {
            return false;
        }
        if (occ.getEffectiveDueAt().isAfter(now)) {
            return false;
        }

        boolean missedAfterDowntime = Duration.between(occ.getEffectiveDueAt(), now).compareTo(missedGraceWindow) > 0;
        String title = missedAfterDowntime ? "Missed: " + r.getTitle() : r.getTitle();
        String baseBody = (r.getMessage() != null && !r.getMessage().isBlank())
                ? r.getMessage()
                : "Reminder scheduled for " + occ.getScheduledDate() + ".";
        String body = missedAfterDowntime
                ? baseBody + " (Missed while offline — have you completed this?)"
                : baseBody;

        NotificationType type = missedAfterDowntime ? NotificationType.REMINDER_MISSED : NotificationType.REMINDER_DUE;
        // Unique key distinguishes initial fire vs each snooze wake-up so snoozes re-notify once and never double-fire
        String dedupeKey = "occ:" + occ.getId() + ":" + (occ.getStatus() == OccurrenceStatus.SNOOZED
                ? "snooze:" + occ.getEffectiveDueAt().getEpochSecond()
                : type.name());

        notificationService.dispatchReminderNotification(occ.getOwner(), r, occ, type, title, body, dedupeKey);

        occ.setStatus(missedAfterDowntime ? OccurrenceStatus.MISSED : OccurrenceStatus.SENT);
        occ.setLastNotifiedAt(now);
        occ.setSnoozedUntil(null);

        if (r.isFollowUpEnabled() && occ.getFollowUpCount() < r.getMaxFollowUpAttempts()) {
            occ.setNextFollowUpAt(now.plus(r.getFollowUpIntervalMinutes(), ChronoUnit.MINUTES));
        } else {
            occ.setNextFollowUpAt(null);
        }
        occurrenceRepository.save(occ);

        // For recurring reminders, automatically schedule the next occurrence so it's always queued!
        if (r.getRecurrenceType() != ReminderRecurrence.ONCE) {
            LocalDate anchor = r.getLastScheduledDate() != null && r.getLastScheduledDate().isAfter(occ.getScheduledDate())
                    ? r.getLastScheduledDate()
                    : occ.getScheduledDate();
            reminderService.ensureNextOccurrence(r, anchor);
            reminderRepository.save(r);
        }
        return true;
    }

    public boolean processSingleFollowUp(Long occurrenceId, Instant now) {
        return Boolean.TRUE.equals(transactionTemplate.execute(status -> doProcessSingleFollowUp(occurrenceId, now)));
    }

    private boolean doProcessSingleFollowUp(Long occurrenceId, Instant now) {
        ReminderOccurrence occ = occurrenceRepository.findByIdForUpdate(occurrenceId).orElse(null);
        if (occ == null) return false;
        Reminder r = occ.getReminder();
        if (r.isDeleted() || r.getStatus() != ReminderStatus.ACTIVE || !r.isFollowUpEnabled()) return false;
        if (occ.getStatus() != OccurrenceStatus.SENT && occ.getStatus() != OccurrenceStatus.MISSED) return false;
        if (occ.getNextFollowUpAt() == null || occ.getNextFollowUpAt().isAfter(now)) return false;
        if (occ.getFollowUpCount() >= r.getMaxFollowUpAttempts()) {
            occ.setNextFollowUpAt(null);
            occurrenceRepository.save(occ);
            return false;
        }

        int attempt = occ.getFollowUpCount() + 1;
        String title = "Follow-up: " + r.getTitle();
        String body = "Have you completed \"" + r.getTitle() + "\"? Mark it done or reschedule it (follow-up "
                + attempt + " of " + r.getMaxFollowUpAttempts() + ").";
        String dedupeKey = "occ:" + occ.getId() + ":followup:" + attempt;

        notificationService.dispatchReminderNotification(
                occ.getOwner(), r, occ, NotificationType.REMINDER_FOLLOW_UP, title, body, dedupeKey
        );

        occ.setFollowUpCount(attempt);
        occ.setLastNotifiedAt(now);
        if (attempt < r.getMaxFollowUpAttempts()) {
            occ.setNextFollowUpAt(now.plus(r.getFollowUpIntervalMinutes(), ChronoUnit.MINUTES));
        } else {
            occ.setNextFollowUpAt(null);
        }
        occurrenceRepository.save(occ);
        return true;
    }
}
