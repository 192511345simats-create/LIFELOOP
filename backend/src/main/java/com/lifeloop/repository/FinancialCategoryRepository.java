package com.lifeloop.repository;

import com.lifeloop.entity.FinancialCategory;
import com.lifeloop.enums.FinancialCategoryType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FinancialCategoryRepository extends JpaRepository<FinancialCategory, Long> {

    @Query("SELECT c FROM FinancialCategory c WHERE (c.owner IS NULL OR c.owner.id = :ownerId) ORDER BY c.categoryType ASC, c.builtIn DESC, c.name ASC")
    List<FinancialCategory> findAvailableForUser(@Param("ownerId") Long ownerId);

    @Query("SELECT c FROM FinancialCategory c WHERE c.id = :id AND (c.owner IS NULL OR c.owner.id = :ownerId)")
    Optional<FinancialCategory> findAvailableByIdForUser(@Param("id") Long id, @Param("ownerId") Long ownerId);

    Optional<FinancialCategory> findByIdAndOwnerIdAndBuiltInFalse(Long id, Long ownerId);

    @Query("SELECT COUNT(c) > 0 FROM FinancialCategory c WHERE (c.owner IS NULL OR c.owner.id = :ownerId) AND c.categoryType = :type AND LOWER(c.name) = LOWER(:name)")
    boolean existsVisibleByNameAndType(
            @Param("ownerId") Long ownerId,
            @Param("name") String name,
            @Param("type") FinancialCategoryType type
    );
}
