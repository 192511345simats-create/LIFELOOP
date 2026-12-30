package com.lifeloop.repository;

import com.lifeloop.entity.Household;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface HouseholdRepository extends JpaRepository<Household, Long> {

    Optional<Household> findByIdAndDeletedFalse(Long id);

    @Query("SELECT DISTINCT h FROM Household h JOIN HouseholdMember m ON m.household = h "
            + "WHERE m.user.id = :userId AND h.deleted = false ORDER BY h.createdAt DESC")
    List<Household> findAllForMember(@Param("userId") Long userId);
}
