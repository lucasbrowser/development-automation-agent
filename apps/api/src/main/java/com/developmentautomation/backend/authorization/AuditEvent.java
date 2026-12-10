package com.developmentautomation.backend.authorization;

import java.time.Instant;
import java.util.UUID;

public record AuditEvent(
        String type,
        String correlationId,
        UUID approvalId,
        String operationId,
        String workspaceId,
        Instant occurredAt,
        String outcome) {
}
