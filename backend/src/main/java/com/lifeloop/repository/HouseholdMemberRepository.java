package com.lifeloop.repository;

import com.lifeloop.entity.HouseholdMember;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface HouseholdMemberRepository extends JpaRepository<HouseholdMember, Long> {

    @Query("SELECT m FROM HouseholdMember m JOIN FETCH m.user WHERE m.household.id = :householdId ORDER BY m.joinedAt ASC")
    List<HouseholdMember> findByHouseholdIdWithUser(@Param("householdId") Long householdId);

    Optional<HouseholdMember> findByHouseholdIdAndUserId(Long householdId, Long userId);

    boolean existsByHouseholdIdAndUserId(Long householdId, Long userId);

    long countByHouseholdId(Long householdId);
}
