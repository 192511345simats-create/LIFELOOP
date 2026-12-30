package com.lifeloop.audit;

import com.lifeloop.enums.AuditAction;

/**
 * Domain event published whenever a security-relevant or auditable action occurs.
 * Never include plaintext passwords, tokens, or secret values in details.
 */
public record AuditDomainEvent(
        Long userId,
        AuditAction action,
        String resourceType,
        String resourceId,
        String ipAddress,
        String details
) {}
