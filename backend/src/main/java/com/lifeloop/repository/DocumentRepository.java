package com.lifeloop.repository;

import com.lifeloop.entity.Document;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Every query enforces strict ownerId scoping for user-data isolation.
 */
public interface DocumentRepository extends JpaRepository<Document, Long> {
    List<Document> findByOwnerIdAndDeletedFalseOrderByCreatedAtDesc(Long ownerId);
    Optional<Document> findByIdAndOwnerIdAndDeletedFalse(Long id, Long ownerId);
}
