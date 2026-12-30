package com.lifeloop.reminder;

import com.lifeloop.audit.AuditDomainEvent;
import com.lifeloop.entity.ImportantDay;
import com.lifeloop.entity.Reminder;
import com.lifeloop.entity.ReminderOccurrence;
import com.lifeloop.entity.User;
import com.lifeloop.enums.AuditAction;
import com.lifeloop.enums.EventRecurrence;
import com.lifeloop.enums.OccurrenceStatus;
import com.lifeloop.enums.ReminderCategory;
import com.lifeloop.enums.ReminderRecurrence;
import com.lifeloop.enums.ReminderStatus;
import com.lifeloop.exception.AppException;
import com.lifeloop.exception.ResourceNotFoundException;
import com.lifeloop.exception.UnauthorizedException;
import com.lifeloop.reminder.ReminderDtos.*;
import com.lifeloop.repository.ImportantDayRepository;
import com.lifeloop.repository.ReminderOccurrenceRepository;
import com.lifeloop.repository.ReminderRepository;
import com.lifeloop.repository.UserRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReminderServiceImpl implements ReminderService {

    private static final Set<OccurrenceStatus> OPEN_STATUSES = EnumSet.of(
            OccurrenceStatus.PENDING, OccurrenceStatus.SENT, OccurrenceStatus.SNOOZED, OccurrenceStatus.MISSED
    );
    private static final Set<OccurrenceStatus> FOLLOW_UP_STATUSES = EnumSet.of(
            OccurrenceStatus.SENT, OccurrenceStatus.MISSED
    );
    private static final Set<OccurrenceStatus> SCHEDULED_OPEN_STATUSES = EnumSet.of(
            OccurrenceStatus.PENDING, OccurrenceStatus.SNOOZED
    );

    private final ReminderRepository reminderRepository;
    private final ReminderOccurrenceRepository occurrenceRepository;
    private final ImportantDayRepository importantDayRepository;
    private final UserRepository userRepository;
    private final RecurrenceCalculator recurrenceCalculator;
    private final ApplicationEventPublisher eventPublisher;

    public ReminderServiceImpl(
            ReminderRepository reminderRepository,
            ReminderOccurrenceRepository occurrenceRepository,
            ImportantDayRepository importantDayRepository,
            UserRepository userRepository,
            RecurrenceCalculator recurrenceCalculator,
            ApplicationEventPublisher eventPublisher
    ) {
        this.reminderRepository = reminderRepository;
        this.occurrenceRepository = occurrenceRepository;
        this.importantDayRepository = importantDayRepository;
        this.userRepository = userRepository;
        this.recurrenceCalculator = recurrenceCalculator;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ReminderResponse> listReminders(Long userId) {
        return reminderRepository.findByOwnerIdAndDeletedFalseOrderByNextDueAtAscCreatedAtDesc(userId).stream()
                .map(this::toReminderResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ReminderDashboardResponse getDashboard(Long userId) {
        User user = userRepository.findById(userId).orElse(null);
        ZoneId userZone = recurrenceCalculator.resolveZone(user != null ? user.getTimezone() : null);
        Instant now = Instant.now();
        LocalDate userToday = LocalDate.now(userZone);

        List<ReminderOccurrence> open = occurrenceRepository.findByOwnerIdAndStatusIn(userId, OPEN_STATUSES);
        List<OccurrenceResponse> overdue = new ArrayList<>();
        List<OccurrenceResponse> today = new ArrayList<>();
        List<OccurrenceResponse> upcoming = new ArrayList<>();
        List<OccurrenceResponse> followUps = new ArrayList<>();

        for (ReminderOccurrence occ : open) {
            if (occ.getReminder().getStatus() == ReminderStatus.PAUSED
                    || occ.getReminder().getStatus() == ReminderStatus.CANCELLED) {
                continue;
            }
            OccurrenceResponse dto = toOccurrenceResponse(occ, now, userToday, userZone);
            if (FOLLOW_UP_STATUSES.contains(occ.getStatus()) && occ.getReminder().isFollowUpEnabled()) {
                followUps.add(dto);
            }
            if (dto.overdue()) {
                overdue.add(dto);
            } else if (dto.dueToday()) {
                today.add(dto);
            } else {
                upcoming.add(dto);
            }
        }

        int activeCount = (int) reminderRepository.findByOwnerIdAndDeletedFalseOrderByNextDueAtAscCreatedAtDesc(userId)
                .stream().filter(r -> r.getStatus() == ReminderStatus.ACTIVE).count();

        return new ReminderDashboardResponse(overdue, today, upcoming, followUps, activeCount);
    }

    @Override
    @Transactional(readOnly = true)
    public List<OccurrenceResponse> getHistory(Long userId, Long reminderId, String ipAddress) {
        findOwnedOrAudit(userId, reminderId, ipAddress);
        ZoneId zone = userZone(userId);
        Instant now = Instant.now();
        LocalDate today = LocalDate.now(zone);
        return occurrenceRepository.findHistoryByReminderId(reminderId, userId).stream()
                .map(o -> toOccurrenceResponse(o, now, today, zone))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<OccurrenceResponse> listAllHistory(Long userId) {
        ZoneId zone = userZone(userId);
        Instant now = Instant.now();
        LocalDate today = LocalDate.now(zone);
        return occurrenceRepository.findAllByOwnerIdWithReminder(userId).stream()
                .filter(o -> o.getStatus() == OccurrenceStatus.COMPLETED
                        || o.getStatus() == OccurrenceStatus.MISSED
                        || o.getStatus() == OccurrenceStatus.CANCELLED)
                .sorted((a, b) -> b.getScheduledFor().compareTo(a.getScheduledFor()))
                .limit(100)
                .map(o -> toOccurrenceResponse(o, now, today, zone))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ReminderResponse getReminder(Long userId, Long reminderId, String ipAddress) {
        return toReminderResponse(findOwnedOrAudit(userId, reminderId, ipAddress));
    }

    @Override
    @Transactional
    public ReminderResponse createReminder(Long userId, ReminderRequest request, String ipAddress) {
        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Authentication required."));
        validateDates(request.startDate(), request.endDate());

        Reminder reminder = new Reminder();
        reminder.setOwner(owner);
        applyRequest(reminder, request, owner.getTimezone());
        reminder.setStatus(ReminderStatus.ACTIVE);
        reminder = reminderRepository.save(reminder);

        ensureNextOccurrence(reminder, null);
        reminder = reminderRepository.save(reminder);

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.REMINDER_CREATED, "Reminder",
                String.valueOf(reminder.getId()), ipAddress,
                "Reminder created (recurrence=" + reminder.getRecurrenceType() + ", interval=" + reminder.getRecurrenceInterval() + ")"
        ));
        return toReminderResponse(reminder);
    }

    @Override
    @Transactional
    public ReminderResponse createFromImportantDay(Long userId, Long importantDayId, String ipAddress) {
        ImportantDay event = importantDayRepository.findByIdAndOwnerIdAndDeletedFalse(importantDayId, userId)
                .orElseThrow(() -> {
                    eventPublisher.publishEvent(new AuditDomainEvent(
                            userId, AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "ImportantDay",
                            String.valueOf(importantDayId), ipAddress, "Attempted reminder link on missing/foreign event"
                    ));
                    return new ResourceNotFoundException("Important day not found.");
                });

        // Prevent duplicate active reminder schedules for the same Important Day
        Optional<Reminder> existing = reminderRepository.findByOwnerIdAndLinkedImportantDayIdAndDeletedFalse(userId, importantDayId);
        if (existing.isPresent()) {
            return toReminderResponse(existing.get());
        }

        User owner = event.getOwner();
        int offsetDays = event.getReminderOffsetDays() != null ? event.getReminderOffsetDays() : 0;
        LocalDate startDate = event.getEventDate().minusDays(offsetDays);
        LocalTime dueTime = event.getEventTime() != null ? event.getEventTime() : LocalTime.of(9, 0);
        ReminderRecurrence recurrence = event.getRecurrenceType() == EventRecurrence.YEARLY
                ? ReminderRecurrence.YEARLY
                : ReminderRecurrence.ONCE;
        String tz = recurrenceCalculator.normalizeTimezone(owner.getTimezone());

        // Advance yearly event start dates so we schedule the next upcoming occurrence, not a past decade
        LocalDate today = LocalDate.now(recurrenceCalculator.resolveZone(tz));
        if (recurrence == ReminderRecurrence.YEARLY && startDate.isBefore(today)) {
            LocalDate next = recurrenceCalculator.nextDateAfter(startDate, today.minusDays(1), null, ReminderRecurrence.YEARLY, 1);
            if (next != null) {
                startDate = next;
            }
        }

        Reminder reminder = new Reminder();
        reminder.setOwner(owner);
        reminder.setTitle(event.getTitle());
        reminder.setMessage(offsetDays == 0
                ? "Today is " + event.getTitle() + "!"
                : "Upcoming in " + offsetDays + " day(s): " + event.getTitle());
        reminder.setCategory(ReminderCategory.IMPORTANT_DAY);
        reminder.setLinkedImportantDay(event);
        reminder.setRecurrenceType(recurrence);
        reminder.setRecurrenceInterval(1);
        reminder.setStartDate(startDate);
        reminder.setDueTime(dueTime);
        reminder.setTimezone(tz);
        reminder.setStatus(ReminderStatus.ACTIVE);
        reminder.setFollowUpEnabled(true);
        reminder.setFollowUpIntervalMinutes(120);
        reminder.setMaxFollowUpAttempts(2);
        reminder = reminderRepository.save(reminder);

        ensureNextOccurrence(reminder, null);
        reminder = reminderRepository.save(reminder);

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.REMINDER_CREATED, "Reminder",
                String.valueOf(reminder.getId()), ipAddress,
                "Linked reminder from ImportantDay#" + importantDayId
        ));
        return toReminderResponse(reminder);
    }

    @Override
    @Transactional
    public ReminderResponse updateReminder(Long userId, Long reminderId, ReminderRequest request, String ipAddress) {
        validateDates(request.startDate(), request.endDate());
        Reminder reminder = findOwnedOrAudit(userId, reminderId, ipAddress);
        applyRequest(reminder, request, reminder.getTimezone());
        reminder = reminderRepository.save(reminder);

        // Update any future PENDING occurrence to reflect new schedule details without losing history
        List<ReminderOccurrence> pending = occurrenceRepository.findHistoryByReminderId(reminderId, userId).stream()
                .filter(o -> o.getStatus() == OccurrenceStatus.PENDING)
                .toList();
        if (pending.isEmpty() && reminder.getStatus() == ReminderStatus.ACTIVE) {
            ensureNextOccurrence(reminder, reminder.getLastScheduledDate());
            reminder = reminderRepository.save(reminder);
        } else if (!pending.isEmpty()) {
            ReminderOccurrence latest = pending.get(0);
            Instant updatedInstant = recurrenceCalculator.toInstant(latest.getScheduledDate(), reminder.getDueTime(), reminder.getTimezone());
            latest.setScheduledFor(updatedInstant);
            latest.setEffectiveDueAt(updatedInstant);
            occurrenceRepository.save(latest);
            reminder.setNextDueAt(updatedInstant);
            reminder = reminderRepository.save(reminder);
        }

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.REMINDER_UPDATED, "Reminder",
                String.valueOf(reminder.getId()), ipAddress, "Reminder updated"
        ));
        return toReminderResponse(reminder);
    }

    @Override
    @Transactional
    public ReminderResponse pauseReminder(Long userId, Long reminderId, String ipAddress) {
        Reminder reminder = findOwnedForUpdateOrAudit(userId, reminderId, ipAddress);
        reminder.setStatus(ReminderStatus.PAUSED);
        reminder = reminderRepository.save(reminder);
        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.REMINDER_PAUSED, "Reminder",
                String.valueOf(reminderId), ipAddress, "Reminder paused"
        ));
        return toReminderResponse(reminder);
    }

    @Override
    @Transactional
    public ReminderResponse resumeReminder(Long userId, Long reminderId, String ipAddress) {
        Reminder reminder = findOwnedForUpdateOrAudit(userId, reminderId, ipAddress);
        if (reminder.getStatus() == ReminderStatus.COMPLETED && reminder.getRecurrenceType() == ReminderRecurrence.ONCE) {
            throw new AppException("Completed one-time reminders cannot be resumed. Create a new reminder or edit its date.", HttpStatus.BAD_REQUEST);
        }

        boolean wasActive = reminder.getStatus() == ReminderStatus.ACTIVE;
        reminder.setStatus(ReminderStatus.ACTIVE);

        // Preserve any existing valid PENDING/SNOOZED occurrence so pause/resume stays idempotent
        // and never creates duplicate future occurrences or touches completed/historical rows.
        List<ReminderOccurrence> existingScheduled = occurrenceRepository.findByReminderIdAndOwnerIdAndStatusIn(
                reminder.getId(), userId, SCHEDULED_OPEN_STATUSES
        );
        if (!existingScheduled.isEmpty()) {
            reminder.setNextDueAt(existingScheduled.get(0).getEffectiveDueAt());
        } else {
            ensureNextOccurrence(reminder, reminder.getLastScheduledDate());
        }

        reminder = reminderRepository.save(reminder);
        if (!wasActive) {
            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.REMINDER_RESUMED, "Reminder",
                    String.valueOf(reminderId), ipAddress, "Reminder resumed"
            ));
        }
        return toReminderResponse(reminder);
    }

    @Override
    @Transactional
    public void deleteReminder(Long userId, Long reminderId, String ipAddress) {
        Reminder reminder = findOwnedOrAudit(userId, reminderId, ipAddress);
        reminder.setDeleted(true);
        reminder.setStatus(ReminderStatus.CANCELLED);
        reminderRepository.save(reminder);

        for (ReminderOccurrence occ : occurrenceRepository.findHistoryByReminderId(reminderId, userId)) {
            if (OPEN_STATUSES.contains(occ.getStatus())) {
                occ.setStatus(OccurrenceStatus.CANCELLED);
                occ.setNextFollowUpAt(null);
                occurrenceRepository.save(occ);
            }
        }

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.REMINDER_DELETED, "Reminder",
                String.valueOf(reminderId), ipAddress, "Reminder soft-deleted"
        ));
    }

    @Override
    @Transactional
    public OccurrenceResponse completeOccurrence(Long userId, Long occurrenceId, CompleteRequest request, String ipAddress) {
        ReminderOccurrence occ = findOwnedOccurrenceOrAudit(userId, occurrenceId, ipAddress);
        return markOccurrenceCompleted(occ, request != null ? request.notes() : null, ipAddress);
    }

    @Override
    @Transactional
    public OccurrenceResponse snoozeOccurrence(Long userId, Long occurrenceId, SnoozeRequest request, String ipAddress) {
        ReminderOccurrence occ = findOwnedOccurrenceOrAudit(userId, occurrenceId, ipAddress);
        if (occ.getStatus() == OccurrenceStatus.COMPLETED || occ.getStatus() == OccurrenceStatus.CANCELLED) {
            throw new AppException("Cannot snooze a completed or cancelled reminder occurrence.", HttpStatus.BAD_REQUEST);
        }
        Instant target = resolveSnoozeTarget(request);
        occ.setStatus(OccurrenceStatus.SNOOZED);
        occ.setSnoozedUntil(target);
        occ.setEffectiveDueAt(target);
        occ.setNextFollowUpAt(null); // Reset follow-up until snoozed time fires again
        if (request != null && request.notes() != null && !request.notes().isBlank()) {
            occ.setNotes(request.notes().trim());
        }
        occ = occurrenceRepository.save(occ);

        Reminder reminder = occ.getReminder();
        if (reminder.getNextDueAt() == null || target.isBefore(reminder.getNextDueAt())) {
            reminder.setNextDueAt(target);
            reminderRepository.save(reminder);
        }

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.REMINDER_OCCURRENCE_SNOOZED, "ReminderOccurrence",
                String.valueOf(occ.getId()), ipAddress, "Snoozed until " + target
        ));
        ZoneId zone = recurrenceCalculator.resolveZone(reminder.getTimezone());
        return toOccurrenceResponse(occ, Instant.now(), LocalDate.now(zone), zone);
    }

    @Override
    @Transactional
    public OccurrenceResponse respondToFollowUp(Long userId, Long occurrenceId, FollowUpResponseRequest request, String ipAddress) {
        ReminderOccurrence occ = findOwnedOccurrenceOrAudit(userId, occurrenceId, ipAddress);
        if (Boolean.TRUE.equals(request.completed())) {
            return markOccurrenceCompleted(occ, request.notes(), ipAddress);
        }
        if (request.rescheduleTo() == null) {
            throw new AppException("Please provide a reschedule date/time when marking a task incomplete.", HttpStatus.BAD_REQUEST);
        }
        return snoozeOccurrence(userId, occurrenceId, new SnoozeRequest(null, request.rescheduleTo(), request.notes()), ipAddress);
    }

    private OccurrenceResponse markOccurrenceCompleted(ReminderOccurrence occ, String notes, String ipAddress) {
        if (occ.getStatus() == OccurrenceStatus.COMPLETED) {
            ZoneId zone = recurrenceCalculator.resolveZone(occ.getReminder().getTimezone());
            return toOccurrenceResponse(occ, Instant.now(), LocalDate.now(zone), zone);
        }
        occ.setStatus(OccurrenceStatus.COMPLETED);
        occ.setCompletedAt(Instant.now());
        occ.setNextFollowUpAt(null); // Immediately stop all follow-ups once completed
        if (notes != null && !notes.isBlank()) {
            occ.setNotes(notes.trim());
        }
        occ = occurrenceRepository.save(occ);

        Reminder reminder = occ.getReminder();
        if (reminder.getRecurrenceType() == ReminderRecurrence.ONCE) {
            reminder.setStatus(ReminderStatus.COMPLETED);
            reminder.setNextDueAt(null);
        } else {
            // Completing one occurrence MUST preserve the recurring schedule and generate the next one!
            LocalDate anchor = reminder.getLastScheduledDate() != null && reminder.getLastScheduledDate().isAfter(occ.getScheduledDate())
                    ? reminder.getLastScheduledDate()
                    : occ.getScheduledDate();
            ensureNextOccurrence(reminder, anchor);
            if (reminder.getNextDueAt() == null && reminder.getEndDate() != null) {
                reminder.setStatus(ReminderStatus.COMPLETED);
            }
        }
        reminderRepository.save(reminder);

        eventPublisher.publishEvent(new AuditDomainEvent(
                occ.getOwner().getId(), AuditAction.REMINDER_OCCURRENCE_COMPLETED, "ReminderOccurrence",
                String.valueOf(occ.getId()), ipAddress, "Completed occurrence for Reminder#" + reminder.getId()
        ));

        ZoneId zone = recurrenceCalculator.resolveZone(reminder.getTimezone());
        return toOccurrenceResponse(occ, Instant.now(), LocalDate.now(zone), zone);
    }

    /**
     * Ensures the next occurrence row exists in DB for an ACTIVE reminder.
     * Protected by UNIQUE(reminder_id, scheduled_date) to stay idempotent under concurrency.
     */
    @Transactional
    public ReminderOccurrence ensureNextOccurrence(Reminder reminder, LocalDate afterDate) {
        if (reminder.getStatus() != ReminderStatus.ACTIVE || reminder.isDeleted()) {
            return null;
        }
        LocalDate nextDate;
        if (afterDate == null && reminder.getLastScheduledDate() == null) {
            nextDate = recurrenceCalculator.initialScheduledDate(reminder.getStartDate(), reminder.getEndDate());
        } else {
            LocalDate ref = afterDate != null ? afterDate : reminder.getLastScheduledDate();
            nextDate = recurrenceCalculator.nextDateAfter(
                    reminder.getStartDate(), ref, reminder.getEndDate(),
                    reminder.getRecurrenceType(), reminder.getRecurrenceInterval()
            );
        }
        if (nextDate == null) {
            reminder.setNextDueAt(null);
            return null;
        }

        Optional<ReminderOccurrence> existing = occurrenceRepository.findByReminderIdAndScheduledDate(reminder.getId(), nextDate);
        if (existing.isPresent()) {
            ReminderOccurrence occ = existing.get();
            if (reminder.getLastScheduledDate() == null || nextDate.isAfter(reminder.getLastScheduledDate())) {
                reminder.setLastScheduledDate(nextDate);
            }
            reminder.setNextDueAt(occ.getEffectiveDueAt());
            return occ;
        }

        Instant dueInstant = recurrenceCalculator.toInstant(nextDate, reminder.getDueTime(), reminder.getTimezone());
        ReminderOccurrence occ = new ReminderOccurrence();
        occ.setReminder(reminder);
        occ.setOwner(reminder.getOwner());
        occ.setScheduledDate(nextDate);
        occ.setScheduledFor(dueInstant);
        occ.setEffectiveDueAt(dueInstant);
        occ.setStatus(OccurrenceStatus.PENDING);
        try {
            occ = occurrenceRepository.saveAndFlush(occ);
        } catch (DataIntegrityViolationException ex) {
            occ = occurrenceRepository.findByReminderIdAndScheduledDate(reminder.getId(), nextDate).orElse(null);
        }
        if (occ != null) {
            reminder.setLastScheduledDate(nextDate);
            reminder.setNextDueAt(occ.getEffectiveDueAt());
        }
        return occ;
    }

    private void applyRequest(Reminder r, ReminderRequest req, String fallbackTz) {
        r.setTitle(req.title().trim());
        r.setMessage(req.message() == null || req.message().isBlank() ? null : req.message().trim());
        r.setCategory(req.category() != null ? req.category() : ReminderCategory.GENERAL);
        r.setRecurrenceType(req.recurrenceType());
        r.setRecurrenceInterval(req.recurrenceInterval() != null ? req.recurrenceInterval() : 1);
        r.setStartDate(req.startDate());
        r.setEndDate(req.endDate());
        r.setDueTime(req.dueTime() != null ? req.dueTime() : LocalTime.of(9, 0));
        r.setTimezone(recurrenceCalculator.normalizeTimezone(
                req.timezone() != null && !req.timezone().isBlank() ? req.timezone() : fallbackTz
        ));
        r.setFollowUpEnabled(req.followUpEnabled() == null || req.followUpEnabled());
        r.setFollowUpIntervalMinutes(req.followUpIntervalMinutes() != null ? req.followUpIntervalMinutes() : 60);
        r.setMaxFollowUpAttempts(req.maxFollowUpAttempts() != null ? req.maxFollowUpAttempts() : 3);
    }

    private void validateDates(LocalDate startDate, LocalDate endDate) {
        if (endDate != null && endDate.isBefore(startDate)) {
            throw new AppException("End date cannot be earlier than start date.", HttpStatus.BAD_REQUEST);
        }
    }

    private Instant resolveSnoozeTarget(SnoozeRequest request) {
        if (request == null) {
            return Instant.now().plus(30, ChronoUnit.MINUTES);
        }
        if (request.snoozeUntil() != null) {
            if (!request.snoozeUntil().isAfter(Instant.now())) {
                throw new AppException("Snooze time must be in the future.", HttpStatus.BAD_REQUEST);
            }
            return request.snoozeUntil();
        }
        int minutes = request.minutes() != null ? request.minutes() : 30;
        return Instant.now().plus(minutes, ChronoUnit.MINUTES);
    }

    private ZoneId userZone(Long userId) {
        User u = userRepository.findById(userId).orElse(null);
        return recurrenceCalculator.resolveZone(u != null ? u.getTimezone() : null);
    }

    private Reminder findOwnedOrAudit(Long userId, Long reminderId, String ipAddress) {
        return reminderRepository.findByIdAndOwnerIdAndDeletedFalse(reminderId, userId)
                .orElseThrow(() -> {
                    eventPublisher.publishEvent(new AuditDomainEvent(
                            userId, AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "Reminder",
                            String.valueOf(reminderId), ipAddress, "Reminder not found or not owned by caller"
                    ));
                    return new ResourceNotFoundException("Reminder not found.");
                });
    }

    private Reminder findOwnedForUpdateOrAudit(Long userId, Long reminderId, String ipAddress) {
        return reminderRepository.findByIdAndOwnerIdForUpdate(reminderId, userId)
                .orElseThrow(() -> {
                    eventPublisher.publishEvent(new AuditDomainEvent(
                            userId, AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "Reminder",
                            String.valueOf(reminderId), ipAddress, "Reminder not found or not owned by caller"
                    ));
                    return new ResourceNotFoundException("Reminder not found.");
                });
    }

    private ReminderOccurrence findOwnedOccurrenceOrAudit(Long userId, Long occurrenceId, String ipAddress) {
        return occurrenceRepository.findByIdAndOwnerId(occurrenceId, userId)
                .filter(o -> !o.getReminder().isDeleted())
                .orElseThrow(() -> {
                    eventPublisher.publishEvent(new AuditDomainEvent(
                            userId, AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "ReminderOccurrence",
                            String.valueOf(occurrenceId), ipAddress, "Occurrence not found or not owned by caller"
                    ));
                    return new ResourceNotFoundException("Reminder occurrence not found.");
                });
    }

    private ReminderResponse toReminderResponse(Reminder r) {
        return new ReminderResponse(
                r.getId(),
                r.getTitle(),
                r.getMessage(),
                r.getCategory(),
                r.getCategory().getLabel(),
                r.getLinkedImportantDay() != null ? r.getLinkedImportantDay().getId() : null,
                r.getRecurrenceType(),
                r.getRecurrenceType().getLabel(),
                r.getRecurrenceInterval(),
                r.getStartDate(),
                r.getEndDate(),
                r.getDueTime(),
                r.getTimezone(),
                r.getStatus(),
                r.isFollowUpEnabled(),
                r.getFollowUpIntervalMinutes(),
                r.getMaxFollowUpAttempts(),
                r.getNextDueAt(),
                r.getCreatedAt(),
                r.getUpdatedAt()
        );
    }

    private OccurrenceResponse toOccurrenceResponse(ReminderOccurrence o, Instant now, LocalDate userToday, ZoneId userZone) {
        Reminder r = o.getReminder();
        LocalDate dueDateInZone = o.getEffectiveDueAt().atZone(userZone).toLocalDate();
        boolean isOpen = OPEN_STATUSES.contains(o.getStatus());
        boolean overdue = isOpen && (o.getStatus() == OccurrenceStatus.MISSED || o.getEffectiveDueAt().isBefore(now));
        boolean dueToday = isOpen && !overdue && dueDateInZone.equals(userToday);

        return new OccurrenceResponse(
                o.getId(),
                r.getId(),
                r.getTitle(),
                r.getMessage(),
                r.getCategory(),
                r.getCategory().getLabel(),
                r.getRecurrenceType(),
                r.getRecurrenceInterval(),
                r.getTimezone(),
                r.getStatus(),
                o.getScheduledDate(),
                o.getScheduledFor(),
                o.getEffectiveDueAt(),
                o.getStatus(),
                o.getFollowUpCount(),
                r.getMaxFollowUpAttempts(),
                r.isFollowUpEnabled(),
                o.getNextFollowUpAt(),
                o.getLastNotifiedAt(),
                o.getCompletedAt(),
                o.getSnoozedUntil(),
                o.getNotes(),
                overdue,
                dueToday
        );
    }
}
