package com.developmentautomation.backend.authorization;

import java.time.Instant;
import java.util.UUID;

public record ApprovalRecord(
        UUID id,
        String correlationId,
        OperationContract contract,
        String parameterHash,
        ApprovalEffects effects,
        Instant createdAt,
        Instant expiresAt,
        ApprovalStatus status,
        String decidedBy,
        Instant decidedAt,
        Instant consumedAt) {
}
