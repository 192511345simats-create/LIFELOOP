package com.lifeloop.repository;

import com.lifeloop.entity.ReminderOccurrence;
import com.lifeloop.enums.OccurrenceStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReminderOccurrenceRepository extends JpaRepository<ReminderOccurrence, Long> {

    Optional<ReminderOccurrence> findByIdAndOwnerId(Long id, Long ownerId);

    Optional<ReminderOccurrence> findByReminderIdAndScheduledDate(Long reminderId, LocalDate scheduledDate);

    boolean existsByReminderIdAndScheduledDate(Long reminderId, LocalDate scheduledDate);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM ReminderOccurrence o JOIN FETCH o.reminder r WHERE o.id = :id")
    Optional<ReminderOccurrence> findByIdForUpdate(@Param("id") Long id);

    @Query("SELECT o FROM ReminderOccurrence o JOIN FETCH o.reminder r WHERE o.owner.id = :ownerId AND r.deleted = false ORDER BY o.effectiveDueAt ASC")
    List<ReminderOccurrence> findAllByOwnerIdWithReminder(@Param("ownerId") Long ownerId);

    @Query("SELECT o FROM ReminderOccurrence o JOIN FETCH o.reminder r WHERE o.owner.id = :ownerId AND r.deleted = false AND o.status IN :statuses ORDER BY o.effectiveDueAt ASC")
    List<ReminderOccurrence> findByOwnerIdAndStatusIn(
            @Param("ownerId") Long ownerId,
            @Param("statuses") Collection<OccurrenceStatus> statuses
    );

    @Query("SELECT o FROM ReminderOccurrence o JOIN FETCH o.reminder r WHERE o.reminder.id = :reminderId AND o.owner.id = :ownerId ORDER BY o.scheduledDate DESC")
    List<ReminderOccurrence> findHistoryByReminderId(@Param("reminderId") Long reminderId, @Param("ownerId") Long ownerId);

    @Query("SELECT o FROM ReminderOccurrence o WHERE o.reminder.id = :reminderId AND o.owner.id = :ownerId AND o.status IN :statuses ORDER BY o.effectiveDueAt ASC")
    List<ReminderOccurrence> findByReminderIdAndOwnerIdAndStatusIn(
            @Param("reminderId") Long reminderId,
            @Param("ownerId") Long ownerId,
            @Param("statuses") Collection<OccurrenceStatus> statuses
    );

    @Query("SELECT o.id FROM ReminderOccurrence o JOIN o.reminder r WHERE r.deleted = false AND r.status = com.lifeloop.enums.ReminderStatus.ACTIVE AND o.status IN (com.lifeloop.enums.OccurrenceStatus.PENDING, com.lifeloop.enums.OccurrenceStatus.SNOOZED) AND o.effectiveDueAt <= :now ORDER BY o.effectiveDueAt ASC")
    List<Long> findDueOccurrenceIds(@Param("now") Instant now);

    @Query("SELECT o.id FROM ReminderOccurrence o JOIN o.reminder r WHERE r.deleted = false AND r.status = com.lifeloop.enums.ReminderStatus.ACTIVE AND r.followUpEnabled = true AND o.status IN (com.lifeloop.enums.OccurrenceStatus.SENT, com.lifeloop.enums.OccurrenceStatus.MISSED) AND o.followUpCount < r.maxFollowUpAttempts AND o.nextFollowUpAt IS NOT NULL AND o.nextFollowUpAt <= :now ORDER BY o.nextFollowUpAt ASC")
    List<Long> findFollowUpDueOccurrenceIds(@Param("now") Instant now);
}
