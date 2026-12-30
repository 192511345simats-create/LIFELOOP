package com.lifeloop.repository;

import com.lifeloop.entity.HouseholdSharedReminder;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface HouseholdSharedReminderRepository extends JpaRepository<HouseholdSharedReminder, Long> {

    Optional<HouseholdSharedReminder> findByHouseholdIdAndReminderId(Long householdId, Long reminderId);

    @Query("SELECT s FROM HouseholdSharedReminder s "
            + "JOIN FETCH s.reminder r "
            + "JOIN FETCH s.household h "
            + "JOIN FETCH s.sharedBy "
            + "LEFT JOIN FETCH s.assignedTo "
            + "WHERE h.deleted = false AND r.deleted = false "
            + "AND EXISTS (SELECT m.id FROM HouseholdMember m WHERE m.household = h AND m.user.id = :userId) "
            + "ORDER BY r.nextDueAt ASC")
    List<HouseholdSharedReminder> findAllAccessibleByUser(@Param("userId") Long userId);

    @Query("SELECT s FROM HouseholdSharedReminder s JOIN FETCH s.reminder WHERE s.household.id = :householdId AND s.sharedBy.id = :userId")
    List<HouseholdSharedReminder> findByHouseholdIdAndSharedById(@Param("householdId") Long householdId, @Param("userId") Long userId);
}
