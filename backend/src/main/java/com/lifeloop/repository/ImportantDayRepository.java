package com.lifeloop.repository;

import com.lifeloop.entity.ImportantDay;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Every query enforces strict ownerId scoping for user-data isolation.
 */
public interface ImportantDayRepository extends JpaRepository<ImportantDay, Long> {
    List<ImportantDay> findByOwnerIdAndDeletedFalse(Long ownerId);
    Optional<ImportantDay> findByIdAndOwnerIdAndDeletedFalse(Long id, Long ownerId);
}
