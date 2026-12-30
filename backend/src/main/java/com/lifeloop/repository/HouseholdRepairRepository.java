package com.lifeloop.repository;

import com.lifeloop.entity.HouseholdRepair;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface HouseholdRepairRepository extends JpaRepository<HouseholdRepair, Long> {

    @Query("SELECT r FROM HouseholdRepair r JOIN FETCH r.asset WHERE r.asset.id = :assetId ORDER BY r.serviceDate DESC, r.id DESC")
    List<HouseholdRepair> findByAssetIdOrderByServiceDateDesc(@Param("assetId") Long assetId);

    @Query("SELECT r FROM HouseholdRepair r JOIN FETCH r.asset a WHERE r.id = :repairId AND a.deleted = false")
    Optional<HouseholdRepair> findByIdWithAsset(@Param("repairId") Long repairId);

    @Query("SELECT DISTINCT r FROM HouseholdRepair r JOIN FETCH r.asset a "
            + "WHERE a.deleted = false AND ("
            + "  a.owner.id = :userId "
            + "  OR (a.sharedWithHousehold = true AND a.household IS NOT NULL AND a.household.deleted = false "
            + "      AND EXISTS (SELECT m.id FROM HouseholdMember m WHERE m.household = a.household AND m.user.id = :userId))"
            + ") ORDER BY r.serviceDate DESC, r.id DESC")
    List<HouseholdRepair> findAllAccessibleByUser(@Param("userId") Long userId);
}
