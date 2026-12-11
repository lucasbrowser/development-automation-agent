package com.developmentautomation.backend.authorization;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence port. Production implementations must make each state change and its audit event atomic. */
public interface AuthorizationPersistence {
    void appendAudit(AuditEvent event);

    void appendAudit(List<AuditEvent> events);

    ApprovalRecord createPending(ApprovalRecord record, List<AuditEvent> events);

    ApprovalRecord recordHumanDecision(UUID approvalId, boolean approved, String actorId,
            Instant decidedAt, AuditEvent event);

    ConsumptionResult consumeOnce(UUID approvalId, String currentParameterHash,
            Instant consumedAt, String correlationId);

    /** Must atomically audit the rejection and invalidate any still-unused matching approval. */
    void recordRejectedAuthorization(UUID approvalId, String correlationId,
            String operationId, String workspaceId, Instant rejectedAt, String reason);

    Optional<ApprovalRecord> findApproval(UUID approvalId);

    enum ConsumptionResult {
        CONSUMED,
        NOT_FOUND,
        NOT_APPROVED,
        EXPIRED,
        HASH_MISMATCH,
        REPLAY
    }
}
