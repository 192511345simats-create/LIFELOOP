package com.lifeloop.repository;

import com.lifeloop.entity.HouseholdItem;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface HouseholdItemRepository extends JpaRepository<HouseholdItem, Long> {

    Optional<HouseholdItem> findByIdAndDeletedFalse(Long id);

    @Query("SELECT DISTINCT i FROM HouseholdItem i "
            + "LEFT JOIN FETCH i.owner "
            + "LEFT JOIN FETCH i.household "
            + "LEFT JOIN FETCH i.assignedTo "
            + "LEFT JOIN FETCH i.linkedReminder "
            + "WHERE i.deleted = false AND ("
            + "  i.owner.id = :userId "
            + "  OR i.assignedTo.id = :userId "
            + "  OR (i.sharedWithHousehold = true AND i.household IS NOT NULL AND i.household.deleted = false "
            + "      AND EXISTS (SELECT m.id FROM HouseholdMember m WHERE m.household = i.household AND m.user.id = :userId))"
            + ") ORDER BY i.dueDate ASC, i.createdAt DESC")
    List<HouseholdItem> findAllAccessibleByUser(@Param("userId") Long userId);

    @Query("SELECT i FROM HouseholdItem i WHERE i.deleted = false AND i.household.id = :householdId")
    List<HouseholdItem> findByHouseholdId(@Param("householdId") Long householdId);
}
