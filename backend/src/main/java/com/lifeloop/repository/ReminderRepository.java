package com.lifeloop.repository;

import com.lifeloop.entity.Reminder;
import com.lifeloop.enums.ReminderStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReminderRepository extends JpaRepository<Reminder, Long> {

    List<Reminder> findByOwnerIdAndDeletedFalseOrderByNextDueAtAscCreatedAtDesc(Long ownerId);

    Optional<Reminder> findByIdAndOwnerIdAndDeletedFalse(Long id, Long ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Reminder r WHERE r.id = :id AND r.owner.id = :ownerId AND r.deleted = false")
    Optional<Reminder> findByIdAndOwnerIdForUpdate(@Param("id") Long id, @Param("ownerId") Long ownerId);

    Optional<Reminder> findByOwnerIdAndLinkedImportantDayIdAndDeletedFalse(Long ownerId, Long importantDayId);

    List<Reminder> findByStatusAndDeletedFalseAndNextDueAtLessThanEqual(ReminderStatus status, Instant upTo);

    @Query("SELECT r FROM Reminder r WHERE r.status = :status AND r.deleted = false AND (r.nextDueAt IS NULL OR r.nextDueAt <= :horizon)")
    List<Reminder> findActiveNeedingSchedule(@Param("status") ReminderStatus status, @Param("horizon") Instant horizon);
}
