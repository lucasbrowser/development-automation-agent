package com.developmentautomation.backend.authorization;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Test-only adapter. It is not a production persistence implementation. */
final class InMemoryAuthorizationPersistence implements AuthorizationPersistence {
    private final Map<UUID, ApprovalRecord> approvals = new HashMap<>();
    private final Map<UUID, ExecutionRun> runs = new HashMap<>();
    private final Map<UUID, String> permitNonces = new HashMap<>();
    private final List<AuditEvent> audit = new ArrayList<>();
    private boolean failNextWrite;

    synchronized void failNextWrite() {
        failNextWrite = true;
    }

    synchronized List<AuditEvent> auditEvents() {
        return List.copyOf(audit);
    }

    @Override
    public synchronized void appendAudit(AuditEvent event) {
        ensureWritable();
        audit.add(event);
    }

    @Override
    public synchronized void appendAudit(List<AuditEvent> events) {
        ensureWritable();
        audit.addAll(events);
    }

    @Override
    public synchronized ApprovalRecord createPending(ApprovalRecord record, List<AuditEvent> events) {
        ensureWritable();
        if (approvals.containsKey(record.id())) {
            throw new IllegalStateException("Duplicate approval id");
        }
        audit.addAll(events);
        approvals.put(record.id(), record);
        return record;
    }

    @Override
    public synchronized ApprovalRecord recordHumanDecision(UUID approvalId, boolean approved,
            String actorId, Instant decidedAt, AuditEvent event) {
        ensureWritable();
        ApprovalRecord current = require(approvalId);
        if (current.status() != ApprovalStatus.PENDING) {
            throw new IllegalStateException("Approval is no longer pending");
        }
        if (!decidedAt.isBefore(current.expiresAt())) {
            audit.add(new AuditEvent("approval.expired", current.correlationId(), approvalId,
                    current.contract().operationId(), current.contract().workspaceId(), decidedAt, "EXPIRED"));
            ApprovalRecord expired = withStatus(current, ApprovalStatus.EXPIRED, null, decidedAt, null);
            approvals.put(approvalId, expired);
            return expired;
        }
        audit.add(event);
        ApprovalRecord decided = withStatus(current,
                approved ? ApprovalStatus.APPROVED : ApprovalStatus.DENIED,
                actorId, decidedAt, null);
        approvals.put(approvalId, decided);
        return decided;
    }

    @Override
    public synchronized ConsumptionResult consumeOnce(UUID approvalId, String currentParameterHash,
            Instant consumedAt, String correlationId) {
        ensureWritable();
        ApprovalRecord current = approvals.get(approvalId);
        if (current == null) {
            audit.add(rejectedEvent(approvalId, correlationId, consumedAt, "NOT_FOUND"));
            return ConsumptionResult.NOT_FOUND;
        }
        if (current.status() == ApprovalStatus.CONSUMED) {
            audit.add(eventFor(current, "authorization.rejected", consumedAt, "REPLAY"));
            return ConsumptionResult.REPLAY;
        }
        if (current.status() == ApprovalStatus.PENDING && !consumedAt.isBefore(current.expiresAt())) {
            audit.add(eventFor(current, "approval.expired", consumedAt, "EXPIRED"));
            approvals.put(approvalId, withStatus(current, ApprovalStatus.EXPIRED, null, consumedAt, null));
            return ConsumptionResult.EXPIRED;
        }
        if (current.status() != ApprovalStatus.APPROVED) {
            audit.add(eventFor(current, "authorization.rejected", consumedAt, "NOT_APPROVED"));
            return ConsumptionResult.NOT_APPROVED;
        }
        if (!consumedAt.isBefore(current.expiresAt())) {
            audit.add(eventFor(current, "authorization.rejected", consumedAt, "EXPIRED"));
            approvals.put(approvalId, withStatus(current, ApprovalStatus.EXPIRED,
                    current.decidedBy(), current.decidedAt(), null));
            return ConsumptionResult.EXPIRED;
        }
        if (!java.security.MessageDigest.isEqual(
                current.parameterHash().getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                currentParameterHash.getBytes(java.nio.charset.StandardCharsets.US_ASCII))) {
            audit.add(eventFor(current, "authorization.rejected", consumedAt, "HASH_MISMATCH"));
            approvals.put(approvalId, withStatus(current, ApprovalStatus.REJECTED,
                    current.decidedBy(), current.decidedAt(), null));
            return ConsumptionResult.HASH_MISMATCH;
        }
        audit.add(eventFor(current, "authorization.consumed", consumedAt, "CONSUMED"));
        approvals.put(approvalId, withStatus(current, ApprovalStatus.CONSUMED,
                current.decidedBy(), current.decidedAt(), consumedAt));
        return ConsumptionResult.CONSUMED;
    }

    @Override
    public synchronized void recordRejectedAuthorization(UUID approvalId, String correlationId,
            String operationId, String workspaceId, Instant rejectedAt, String reason) {
        ensureWritable();
        audit.add(new AuditEvent("authorization.rejected", correlationId, approvalId,
                operationId, workspaceId, rejectedAt, reason));
        ApprovalRecord current = approvalId == null ? null : approvals.get(approvalId);
        if (current != null && current.status() != ApprovalStatus.CONSUMED) {
            approvals.put(approvalId, withStatus(current, ApprovalStatus.REJECTED,
                    current.decidedBy(), current.decidedAt(), null));
        }
    }

    @Override
    public synchronized ExecutionStartResult consumeForExecution(UUID approvalId, OperationContract contract,
            String parameterHash, Instant startedAt) {
        ensureWritable();
        for (ExecutionRun existing : runs.values()) {
            if (existing.approvalId().equals(approvalId)) {
                return new ExecutionStartResult(ConsumptionResult.REPLAY, existing);
            }
        }
        ApprovalRecord current = approvals.get(approvalId);
        ConsumptionResult result = consumeOnce(approvalId, parameterHash, startedAt, contract.correlationId());
        if (result != ConsumptionResult.CONSUMED) return new ExecutionStartResult(result, null);
        UUID runId = UUID.randomUUID();
        ExecutionRun run = new ExecutionRun(runId, approvalId, contract, parameterHash,
                ExecutionRun.Status.DISPATCHING, startedAt, null, null, null, "", "");
        runs.put(runId, run);
        audit.add(eventFor(current, "execution.dispatch.requested", startedAt, "DISPATCHING"));
        return new ExecutionStartResult(result, run);
    }

    @Override
    public synchronized Optional<ExecutionRun> findExecutionByApproval(UUID approvalId) {
        return runs.values().stream().filter(run -> run.approvalId().equals(approvalId)).findFirst();
    }

    @Override
    public synchronized Optional<ExecutionRun> findExecution(UUID runId) {
        return Optional.ofNullable(runs.get(runId));
    }

    @Override
    public synchronized ExecutionPermit grantExecutionPermit(UUID runId, String nonce, String nonceHash,
            OperationContract claimedContract, String claimedParameterHash, Instant now, Instant expiresAt) {
        ExecutionRun run = runs.get(runId);
        if (run == null || run.status() != ExecutionRun.Status.DISPATCHING
                || !run.contract().equals(claimedContract)
                || !run.parameterHash().equals(claimedParameterHash)
                || permitNonces.containsKey(runId)) throw new IllegalStateException("Permit rejected");
        permitNonces.put(runId, nonceHash);
        audit.add(eventFor(approvals.get(run.approvalId()), "authorization.validated", now, "PERMIT_ISSUED"));
        return new ExecutionPermit(runId, nonce, run.parameterHash(), expiresAt, true);
    }

    @Override
    public synchronized ExecutionRun markExecutionStarted(UUID runId, String nonceHash, Instant startedAt) {
        ExecutionRun run = requireRun(runId);
        if (!nonceHash.equals(permitNonces.get(runId))) throw new IllegalStateException("Permit required");
        ExecutionRun updated = new ExecutionRun(run.id(), run.approvalId(), run.contract(), run.parameterHash(),
                ExecutionRun.Status.RUNNING, run.createdAt(), startedAt, null, null, "", "");
        runs.put(runId, updated);
        audit.add(eventFor(approvals.get(run.approvalId()), "execution.started", startedAt, "RUNNING"));
        return updated;
    }

    @Override
    public synchronized ExecutionRun finishExecution(UUID runId, String nonceHash, ExecutionRun.Status status, Integer exitCode,
            String stdout, String stderr, Instant finishedAt) {
        ExecutionRun run = requireRun(runId);
        if (!nonceHash.equals(permitNonces.get(runId))) throw new IllegalStateException("Permit required");
        ExecutionRun updated = new ExecutionRun(run.id(), run.approvalId(), run.contract(), run.parameterHash(),
                status, run.createdAt(), run.startedAt(), finishedAt, exitCode, stdout, stderr);
        runs.put(runId, updated);
        audit.add(eventFor(approvals.get(run.approvalId()), "execution." + status.name().toLowerCase(), finishedAt,
                status.name()));
        return updated;
    }

    @Override
    public synchronized ExecutionRun markExecutionIndeterminate(UUID runId, String reason, Instant at) {
        ExecutionRun run = requireRun(runId);
        ExecutionRun updated = new ExecutionRun(run.id(), run.approvalId(), run.contract(), run.parameterHash(),
                ExecutionRun.Status.INDETERMINATE, run.createdAt(), run.startedAt(), at, null, "", reason);
        runs.put(runId, updated);
        audit.add(eventFor(approvals.get(run.approvalId()), "execution.indeterminate", at, "INDETERMINATE"));
        return updated;
    }

    @Override
    public synchronized ExecutionRun rejectExecution(UUID runId, String reason, Instant at) {
        ExecutionRun run = requireRun(runId);
        ExecutionRun updated = new ExecutionRun(run.id(), run.approvalId(), run.contract(), run.parameterHash(),
                ExecutionRun.Status.REJECTED, run.createdAt(), null, at, null, "", reason);
        runs.put(runId, updated);
        audit.add(eventFor(approvals.get(run.approvalId()), "execution.rejected", at, "REJECTED"));
        return updated;
    }

    @Override
    public synchronized void recordExecutionReplay(UUID approvalId, Instant at) {
        findExecutionByApproval(approvalId).ifPresent(run -> audit.add(eventFor(
                approvals.get(approvalId), "execution.rejected", at, "REPLAY")));
    }

    @Override
    public synchronized void markOrphanedExecutionsIndeterminate(Instant at) {
        for (ExecutionRun run : List.copyOf(runs.values())) {
            if (run.status() == ExecutionRun.Status.DISPATCHING || run.status() == ExecutionRun.Status.RUNNING) {
                markExecutionIndeterminate(run.id(), "Backend restarted while execution was in progress", at);
            }
        }
    }

    private ExecutionRun requireRun(UUID id) {
        ExecutionRun run = runs.get(id);
        if (run == null) throw new IllegalArgumentException("Execution run not found");
        return run;
    }

    @Override
    public synchronized Optional<ApprovalRecord> findApproval(UUID approvalId) {
        return Optional.ofNullable(approvals.get(approvalId));
    }

    private void ensureWritable() {
        if (failNextWrite) {
            failNextWrite = false;
            throw new IllegalStateException("Simulated persistence failure");
        }
    }

    private ApprovalRecord require(UUID id) {
        ApprovalRecord record = approvals.get(id);
        if (record == null) {
            throw new IllegalArgumentException("Approval not found");
        }
        return record;
    }

    private static ApprovalRecord withStatus(ApprovalRecord current, ApprovalStatus status,
            String actor, Instant decidedAt, Instant consumedAt) {
        return new ApprovalRecord(current.id(), current.correlationId(), current.contract(),
                current.parameterHash(), current.effects(), current.createdAt(), current.expiresAt(),
                status, actor, decidedAt, consumedAt);
    }

    private static AuditEvent eventFor(ApprovalRecord current, String type, Instant when, String outcome) {
        return new AuditEvent(type, current.correlationId(), current.id(),
                current.contract().operationId(), current.contract().workspaceId(), when, outcome);
    }

    private static AuditEvent rejectedEvent(UUID id, String correlationId, Instant when, String outcome) {
        return new AuditEvent("authorization.rejected", correlationId, id,
                null, null, when, outcome);
    }
}
