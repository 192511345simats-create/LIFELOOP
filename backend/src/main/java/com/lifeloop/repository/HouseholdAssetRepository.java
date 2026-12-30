package com.lifeloop.repository;

import com.lifeloop.entity.HouseholdAsset;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface HouseholdAssetRepository extends JpaRepository<HouseholdAsset, Long> {

    Optional<HouseholdAsset> findByIdAndDeletedFalse(Long id);

    @Query("SELECT DISTINCT a FROM HouseholdAsset a "
            + "LEFT JOIN FETCH a.owner "
            + "LEFT JOIN FETCH a.household "
            + "LEFT JOIN FETCH a.invoiceDocument "
            + "LEFT JOIN FETCH a.warrantyDocument "
            + "LEFT JOIN FETCH a.warrantyReminder "
            + "WHERE a.deleted = false AND ("
            + "  a.owner.id = :userId "
            + "  OR (a.sharedWithHousehold = true AND a.household IS NOT NULL AND a.household.deleted = false "
            + "      AND EXISTS (SELECT m.id FROM HouseholdMember m WHERE m.household = a.household AND m.user.id = :userId))"
            + ") ORDER BY a.createdAt DESC")
    List<HouseholdAsset> findAllAccessibleByUser(@Param("userId") Long userId);

    @Query("SELECT a FROM HouseholdAsset a WHERE a.deleted = false AND a.owner.id = :ownerId AND a.household.id = :householdId")
    List<HouseholdAsset> findByOwnerAndHousehold(@Param("ownerId") Long ownerId, @Param("householdId") Long householdId);
}
