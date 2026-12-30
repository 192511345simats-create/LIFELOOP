package com.lifeloop.repository;

import com.lifeloop.entity.AuditLog;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
    List<AuditLog> findTop50ByUserIdOrderByCreatedAtDesc(Long userId);
    List<AuditLog> findTop30ByResourceTypeAndResourceIdOrderByCreatedAtDesc(String resourceType, String resourceId);
}
