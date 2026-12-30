package com.lifeloop.audit;

import com.lifeloop.entity.AuditLog;
import com.lifeloop.repository.AuditLogRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Observer pattern listener that persists audit domain events in a new
 * transaction after the calling transaction completes, so:
 * - committed actions (e.g., USER_REGISTERED) satisfy FK constraints cleanly, and
 * - rolled-back security events (e.g., UNAUTHORIZED_ACCESS_ATTEMPT) are still persisted.
 */
@Component
public class AuditEventListener {

    private final AuditLogRepository auditLogRepository;

    public AuditEventListener(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMPLETION, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onAuditEvent(AuditDomainEvent event) {
        AuditLog entry = new AuditLog(
                event.userId(),
                event.action(),
                event.resourceType(),
                event.resourceId(),
                event.ipAddress(),
                event.details()
        );
        auditLogRepository.save(entry);
    }
}
