package com.lifeloop.events;

import com.lifeloop.audit.AuditDomainEvent;
import com.lifeloop.entity.ImportantDay;
import com.lifeloop.entity.User;
import com.lifeloop.enums.AuditAction;
import com.lifeloop.enums.EventCategory;
import com.lifeloop.enums.EventRecurrence;
import com.lifeloop.events.ImportantDayDtos.ImportantDayRequest;
import com.lifeloop.events.ImportantDayDtos.ImportantDayResponse;
import com.lifeloop.exception.ResourceNotFoundException;
import com.lifeloop.exception.UnauthorizedException;
import com.lifeloop.repository.ImportantDayRepository;
import com.lifeloop.repository.UserRepository;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Month;
import java.time.Year;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages Important Days & Events with yearly recurrence calculation (including leap-year Feb 29 handling),
 * chronological ordering, and strict per-user ownership isolation.
 * Reminder offsets are stored as metadata for the persistent Reminder Engine (Phase 4 Task 2).
 */
@Service
public class ImportantDayServiceImpl implements ImportantDayService {

    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Kolkata");

    private final ImportantDayRepository repository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;

    public ImportantDayServiceImpl(
            ImportantDayRepository repository,
            UserRepository userRepository,
            ApplicationEventPublisher eventPublisher
    ) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ImportantDayResponse> listEvents(
            Long userId, String query, EventCategory category, EventRecurrence recurrence, boolean includePast
    ) {
        LocalDate today = todayForUser(userId);
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);

        Stream<ImportantDayResponse> stream = repository.findByOwnerIdAndDeletedFalse(userId).stream()
                .filter(e -> category == null || e.getCategory() == category)
                .filter(e -> recurrence == null || e.getRecurrenceType() == recurrence)
                .filter(e -> q.isEmpty()
                        || e.getTitle().toLowerCase(Locale.ROOT).contains(q)
                        || (e.getDescription() != null && e.getDescription().toLowerCase(Locale.ROOT).contains(q))
                        || e.getCategory().getLabel().toLowerCase(Locale.ROOT).contains(q))
                .map(e -> toResponse(e, today))
                .filter(r -> includePast || !r.past());

        return stream.sorted(CHRONOLOGICAL_ORDER).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ImportantDayResponse> listUpcoming(Long userId, Integer withinDays, Integer limit) {
        LocalDate today = todayForUser(userId);
        Stream<ImportantDayResponse> stream = repository.findByOwnerIdAndDeletedFalse(userId).stream()
                .map(e -> toResponse(e, today))
                .filter(r -> !r.past())
                .filter(r -> withinDays == null || r.daysUntil() <= withinDays)
                .sorted(CHRONOLOGICAL_ORDER);

        if (limit != null && limit > 0) {
            stream = stream.limit(Math.min(limit, 100));
        }
        return stream.toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ImportantDayResponse getEvent(Long userId, Long eventId, String ipAddress) {
        ImportantDay event = findOwnedOrAudit(userId, eventId, ipAddress);
        return toResponse(event, todayForUser(userId));
    }

    @Override
    @Transactional
    public ImportantDayResponse createEvent(Long userId, ImportantDayRequest request, String ipAddress) {
        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Authentication required."));

        ImportantDay event = new ImportantDay();
        event.setOwner(owner);
        applyFields(event, request);
        event = repository.save(event);

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.IMPORTANT_DAY_CREATED, "ImportantDay",
                String.valueOf(event.getId()), ipAddress,
                "Event created (category=" + event.getCategory() + ", recurrence=" + event.getRecurrenceType() + ")"
        ));
        return toResponse(event, todayForUser(owner));
    }

    @Override
    @Transactional
    public ImportantDayResponse updateEvent(Long userId, Long eventId, ImportantDayRequest request, String ipAddress) {
        ImportantDay event = findOwnedOrAudit(userId, eventId, ipAddress);
        applyFields(event, request);
        event = repository.save(event);

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.IMPORTANT_DAY_UPDATED, "ImportantDay",
                String.valueOf(event.getId()), ipAddress, "Event updated"
        ));
        return toResponse(event, todayForUser(userId));
    }

    @Override
    @Transactional
    public void deleteEvent(Long userId, Long eventId, String ipAddress) {
        ImportantDay event = findOwnedOrAudit(userId, eventId, ipAddress);
        event.setDeleted(true);
        repository.save(event);

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.IMPORTANT_DAY_DELETED, "ImportantDay",
                String.valueOf(eventId), ipAddress, "Event soft-deleted"
        ));
    }

    public static LocalDate computeNextOccurrence(LocalDate eventDate, EventRecurrence recurrence, LocalDate today) {
        if (recurrence != EventRecurrence.YEARLY) {
            return eventDate;
        }
        LocalDate candidate = resolveDateInYear(eventDate, today.getYear());
        if (candidate.isBefore(today)) {
            candidate = resolveDateInYear(eventDate, today.getYear() + 1);
        }
        return candidate;
    }

    private static LocalDate resolveDateInYear(LocalDate base, int year) {
        if (base.getMonth() == Month.FEBRUARY && base.getDayOfMonth() == 29 && !Year.isLeap(year)) {
            return LocalDate.of(year, Month.FEBRUARY, 28);
        }
        return LocalDate.of(year, base.getMonth(), base.getDayOfMonth());
    }

    private void applyFields(ImportantDay event, ImportantDayRequest request) {
        event.setTitle(request.title().trim());
        event.setDescription(normalizeOptional(request.description()));
        event.setEventDate(request.eventDate());
        event.setEventTime(request.eventTime());
        event.setCategory(request.category());
        event.setRecurrenceType(resolveRecurrence(request.category(), request.recurrenceType()));
        event.setReminderOffsetDays(request.reminderOffsetDays());
    }

    private EventRecurrence resolveRecurrence(EventCategory category, EventRecurrence requested) {
        if (requested != null) return requested;
        // Sensible default: birthdays & anniversaries default to yearly unless caller explicitly sets NONE
        return (category == EventCategory.BIRTHDAY || category == EventCategory.ANNIVERSARY)
                ? EventRecurrence.YEARLY
                : EventRecurrence.NONE;
    }

    private ImportantDayResponse toResponse(ImportantDay e, LocalDate today) {
        LocalDate next = computeNextOccurrence(e.getEventDate(), e.getRecurrenceType(), today);
        long daysUntil = ChronoUnit.DAYS.between(today, next);
        boolean isPast = daysUntil < 0;
        boolean isToday = daysUntil == 0;
        LocalDate reminderTarget = e.getReminderOffsetDays() != null
                ? next.minusDays(e.getReminderOffsetDays())
                : null;

        return new ImportantDayResponse(
                e.getId(),
                e.getTitle(),
                e.getDescription(),
                e.getEventDate(),
                e.getEventTime(),
                e.getCategory(),
                e.getCategory().getLabel(),
                e.getRecurrenceType(),
                e.getReminderOffsetDays(),
                next,
                daysUntil,
                reminderTarget,
                isToday,
                isPast,
                e.getCreatedAt(),
                e.getUpdatedAt()
        );
    }

    private LocalDate todayForUser(Long userId) {
        User user = userRepository.findById(userId).orElse(null);
        return todayForUser(user);
    }

    private LocalDate todayForUser(User user) {
        ZoneId zone = DEFAULT_ZONE;
        if (user != null && user.getTimezone() != null && !user.getTimezone().isBlank()) {
            try {
                zone = ZoneId.of(user.getTimezone().trim());
            } catch (DateTimeException ignored) {
                zone = DEFAULT_ZONE;
            }
        }
        return LocalDate.now(zone);
    }

    private ImportantDay findOwnedOrAudit(Long userId, Long eventId, String ipAddress) {
        return repository.findByIdAndOwnerIdAndDeletedFalse(eventId, userId)
                .orElseThrow(() -> {
                    eventPublisher.publishEvent(new AuditDomainEvent(
                            userId, AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "ImportantDay",
                            String.valueOf(eventId), ipAddress, "Event not found or not owned by caller"
                    ));
                    return new ResourceNotFoundException("Event not found.");
                });
    }

    private static final Comparator<ImportantDayResponse> CHRONOLOGICAL_ORDER = Comparator
            .comparing(ImportantDayResponse::past) // upcoming first, past last
            .thenComparing(r -> r.past() ? -r.daysUntil() : r.daysUntil())
            .thenComparing(r -> r.eventTime() != null ? r.eventTime() : LocalTime.MAX)
            .thenComparing(r -> r.title().toLowerCase(Locale.ROOT));

    private static String normalizeOptional(String v) {
        if (v == null || v.isBlank()) return null;
        return v.trim();
    }
}
