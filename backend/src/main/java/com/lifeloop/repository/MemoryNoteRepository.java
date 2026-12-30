package com.lifeloop.repository;

import com.lifeloop.entity.MemoryNote;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Every query enforces explicit ownerId scoping to guarantee user-data isolation.
 */
public interface MemoryNoteRepository extends JpaRepository<MemoryNote, Long> {
    List<MemoryNote> findByOwnerIdAndDeletedFalseOrderByPinnedDescUpdatedAtDesc(Long ownerId);
    Optional<MemoryNote> findByIdAndOwnerIdAndDeletedFalse(Long id, Long ownerId);
}
