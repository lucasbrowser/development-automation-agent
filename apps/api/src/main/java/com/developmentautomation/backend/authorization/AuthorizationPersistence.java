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

    ExecutionStartResult consumeForExecution(UUID approvalId, OperationContract contract,
            String parameterHash, Instant startedAt);

    Optional<ExecutionRun> findExecutionByApproval(UUID approvalId);

    Optional<ExecutionRun> findExecution(UUID runId);

    ExecutionPermit grantExecutionPermit(UUID runId, String nonce, String nonceHash, OperationContract claimedContract,
            String claimedParameterHash, Instant now, Instant permitExpiresAt);

    ExecutionRun markExecutionStarted(UUID runId, String nonceHash, Instant startedAt);

    ExecutionRun finishExecution(UUID runId, String nonceHash, ExecutionRun.Status status, Integer exitCode,
            String stdout, String stderr, Instant finishedAt);

    ExecutionRun markExecutionIndeterminate(UUID runId, String reason, Instant at);

    ExecutionRun rejectExecution(UUID runId, String reason, Instant at);

    void recordExecutionReplay(UUID approvalId, Instant at);

    void markOrphanedExecutionsIndeterminate(Instant at);

    Optional<ApprovalRecord> findApproval(UUID approvalId);

    enum ConsumptionResult {
        CONSUMED,
        NOT_FOUND,
        NOT_APPROVED,
        EXPIRED,
        HASH_MISMATCH,
        REPLAY
    }

    record ExecutionStartResult(ConsumptionResult result, ExecutionRun run) { }
}
