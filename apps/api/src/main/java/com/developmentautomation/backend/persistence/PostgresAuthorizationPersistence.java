package com.developmentautomation.backend.persistence;

import com.developmentautomation.backend.authorization.ApprovalEffects;
import com.developmentautomation.backend.authorization.ApprovalRecord;
import com.developmentautomation.backend.authorization.ApprovalStatus;
import com.developmentautomation.backend.authorization.AuditEvent;
import com.developmentautomation.backend.authorization.AuthorizationPersistence;
import com.developmentautomation.backend.authorization.ExecutionPermit;
import com.developmentautomation.backend.authorization.ExecutionRun;
import com.developmentautomation.backend.authorization.OperationContract;
import com.developmentautomation.backend.authorization.WritePolicy;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class PostgresAuthorizationPersistence implements AuthorizationPersistence {
    private static final RowMapper<ApprovalRecord> APPROVAL_MAPPER = PostgresAuthorizationPersistence::mapApproval;
    private final JdbcTemplate jdbc;

    public PostgresAuthorizationPersistence(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void appendAudit(AuditEvent event) {
        appendAudit(List.of(event));
    }

    @Override
    @Transactional
    public void appendAudit(List<AuditEvent> events) {
        events.forEach(this::insertAudit);
    }

    @Override
    @Transactional
    public ApprovalRecord createPending(ApprovalRecord record, List<AuditEvent> events) {
        OperationContract c = record.contract();
        jdbc.update("""
                INSERT INTO approvals (id, correlation_id, operation_id, operation_version, workspace_id,
                    workspace_root, destination_relative_path, content, write_policy, parameter_hash,
                    created_at, expires_at, status, decided_by, decided_at, consumed_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, record.id(), record.correlationId(), c.operationId(), c.version(), c.workspaceId(),
                c.workspaceRoot().toString(), c.destinationRelativePath(), c.content(), c.writePolicy().name(),
                record.parameterHash(), timestamp(record.createdAt()), timestamp(record.expiresAt()), record.status().name(),
                record.decidedBy(), timestamp(record.decidedAt()), timestamp(record.consumedAt()));
        events.forEach(this::insertAudit);
        return record;
    }

    @Override
    @Transactional
    public ApprovalRecord recordHumanDecision(UUID approvalId, boolean approved, String actorId,
            Instant decidedAt, AuditEvent event) {
        ApprovalRecord current = selectForUpdate(approvalId)
                .orElseThrow(() -> new IllegalArgumentException("Approval not found"));
        if (current.status() != ApprovalStatus.PENDING) {
            throw new IllegalStateException("Approval is no longer pending");
        }
        if (!decidedAt.isBefore(current.expiresAt())) {
            jdbc.update("UPDATE approvals SET status='EXPIRED' WHERE id=?", approvalId);
            insertAudit(new AuditEvent("approval.expired", current.correlationId(), approvalId,
                    current.contract().operationId(), current.contract().workspaceId(), decidedAt, "EXPIRED"));
            return with(current, ApprovalStatus.EXPIRED, null, null, null);
        }
        ApprovalStatus status = approved ? ApprovalStatus.APPROVED : ApprovalStatus.DENIED;
        jdbc.update("UPDATE approvals SET status=?, decided_by=?, decided_at=? WHERE id=?",
                status.name(), actorId, timestamp(decidedAt), approvalId);
        insertAudit(event);
        return with(current, status, actorId, decidedAt, null);
    }

    @Override
    @Transactional
    public ConsumptionResult consumeOnce(UUID approvalId, String currentParameterHash,
            Instant consumedAt, String correlationId) {
        Optional<ApprovalRecord> selected = selectForUpdate(approvalId);
        if (selected.isEmpty()) {
            insertAudit(new AuditEvent("authorization.rejected", correlationId, null,
                    null, null, consumedAt, "NOT_FOUND"));
            return ConsumptionResult.NOT_FOUND;
        }
        ApprovalRecord current = selected.get();
        if (current.status() == ApprovalStatus.CONSUMED) {
            auditFor(current, "authorization.rejected", consumedAt, "REPLAY");
            return ConsumptionResult.REPLAY;
        }
        if ((current.status() == ApprovalStatus.PENDING || current.status() == ApprovalStatus.APPROVED)
                && !consumedAt.isBefore(current.expiresAt())) {
            jdbc.update("UPDATE approvals SET status='EXPIRED' WHERE id=?", approvalId);
            auditFor(current, "authorization.rejected", consumedAt, "EXPIRED");
            return ConsumptionResult.EXPIRED;
        }
        if (current.status() != ApprovalStatus.APPROVED) {
            auditFor(current, "authorization.rejected", consumedAt, "NOT_APPROVED");
            return ConsumptionResult.NOT_APPROVED;
        }
        if (!MessageDigestSupport.constantTimeEquals(current.parameterHash(), currentParameterHash)) {
            jdbc.update("UPDATE approvals SET status='REJECTED' WHERE id=?", approvalId);
            auditFor(current, "authorization.rejected", consumedAt, "HASH_MISMATCH");
            return ConsumptionResult.HASH_MISMATCH;
        }
        int changed = jdbc.update("UPDATE approvals SET status='CONSUMED', consumed_at=? WHERE id=? AND status='APPROVED'",
                timestamp(consumedAt), approvalId);
        if (changed != 1) {
            auditFor(current, "authorization.rejected", consumedAt, "REPLAY");
            return ConsumptionResult.REPLAY;
        }
        auditFor(current, "authorization.consumed", consumedAt, "CONSUMED");
        return ConsumptionResult.CONSUMED;
    }

    @Override
    @Transactional
    public void recordRejectedAuthorization(UUID approvalId, String correlationId,
            String operationId, String workspaceId, Instant rejectedAt, String reason) {
        UUID auditApprovalId = approvalId;
        if (approvalId != null) {
            int updated = jdbc.update("UPDATE approvals SET status='REJECTED' WHERE id=? AND status <> 'CONSUMED'", approvalId);
            if (updated == 0 && jdbc.queryForObject("SELECT count(*) FROM approvals WHERE id=?", Integer.class, approvalId) == 0) {
                auditApprovalId = null;
            }
        }
        insertAudit(new AuditEvent("authorization.rejected", correlationId, auditApprovalId,
                operationId, workspaceId, rejectedAt, reason));
    }

    @Override
    @Transactional
    public ExecutionStartResult consumeForExecution(UUID approvalId, OperationContract contract,
            String parameterHash, Instant startedAt) {
        Optional<ExecutionRun> previous = findExecutionByApproval(approvalId);
        if (previous.isPresent()) {
            return new ExecutionStartResult(ConsumptionResult.REPLAY, previous.get());
        }
        Optional<ApprovalRecord> selected = selectForUpdate(approvalId);
        if (selected.isEmpty()) {
            insertAudit(new AuditEvent("execution.rejected", contract.correlationId(), null,
                    contract.operationId(), contract.workspaceId(), startedAt, "NOT_FOUND"));
            return new ExecutionStartResult(ConsumptionResult.NOT_FOUND, null);
        }
        ApprovalRecord current = selected.get();
        if (current.status() == ApprovalStatus.CONSUMED) {
            auditFor(current, "execution.rejected", startedAt, "REPLAY");
            return new ExecutionStartResult(ConsumptionResult.REPLAY, null);
        }
        if (current.status() != ApprovalStatus.APPROVED) {
            auditFor(current, "execution.rejected", startedAt, "NOT_APPROVED");
            return new ExecutionStartResult(ConsumptionResult.NOT_APPROVED, null);
        }
        if (!startedAt.isBefore(current.expiresAt())) {
            jdbc.update("UPDATE approvals SET status='EXPIRED' WHERE id=?", approvalId);
            auditFor(current, "execution.rejected", startedAt, "EXPIRED");
            return new ExecutionStartResult(ConsumptionResult.EXPIRED, null);
        }
        if (!MessageDigestSupport.constantTimeEquals(current.parameterHash(), parameterHash)
                || !current.contract().equals(contract)) {
            jdbc.update("UPDATE approvals SET status='REJECTED' WHERE id=?", approvalId);
            auditFor(current, "execution.rejected", startedAt, "HASH_MISMATCH");
            return new ExecutionStartResult(ConsumptionResult.HASH_MISMATCH, null);
        }

        UUID runId = UUID.randomUUID();
        jdbc.update("UPDATE approvals SET status='CONSUMED', consumed_at=? WHERE id=? AND status='APPROVED'",
                timestamp(startedAt), approvalId);
        jdbc.update("""
                INSERT INTO execution_runs (id, approval_id, correlation_id, operation_id, operation_version,
                    workspace_id, workspace_root, destination_relative_path, content, write_policy,
                    parameter_hash, status, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'DISPATCHING', ?)
                """, runId, approvalId, contract.correlationId(), contract.operationId(), contract.version(),
                contract.workspaceId(), contract.workspaceRoot().toString(), contract.destinationRelativePath(),
                contract.content(), contract.writePolicy().name(), parameterHash, timestamp(startedAt));
        auditFor(current, "authorization.consumed", startedAt, "CONSUMED");
        auditFor(current, "execution.dispatch.requested", startedAt, "DISPATCHING");
        return new ExecutionStartResult(ConsumptionResult.CONSUMED, readRun(runId).orElseThrow());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ExecutionRun> findExecutionByApproval(UUID approvalId) {
        return jdbc.query("SELECT * FROM execution_runs WHERE approval_id=?", EXECUTION_RUN_MAPPER, approvalId)
                .stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ExecutionRun> findExecution(UUID runId) {
        return readRun(runId);
    }

    @Override
    @Transactional
    public ExecutionPermit grantExecutionPermit(UUID runId, String nonce, String nonceHash,
            OperationContract claimedContract, String claimedParameterHash,
            Instant now, Instant permitExpiresAt) {
        ExecutionRun run = readRunForUpdate(runId)
                .orElseThrow(() -> new IllegalArgumentException("Execution run not found"));
        ApprovalRecord approval = selectForUpdate(run.approvalId()).orElse(null);
        if (approval == null) return deniedPermit(run, now);
        boolean valid = run.status() == ExecutionRun.Status.DISPATCHING
                && approval.status() == ApprovalStatus.CONSUMED
                && now.isBefore(approval.expiresAt())
                && run.contract().equals(claimedContract)
                && MessageDigestSupport.constantTimeEquals(run.parameterHash(), claimedParameterHash)
                && MessageDigestSupport.constantTimeEquals(run.parameterHash(),
                        com.developmentautomation.backend.authorization.OperationParameterHash.calculate(claimedContract));
        if (!valid) {
            return deniedPermit(run, now);
        }
        Instant maximumExpiry = now.plusSeconds(30);
        Instant expiresAt = permitExpiresAt.isBefore(maximumExpiry) ? permitExpiresAt : maximumExpiry;
        if (!expiresAt.isAfter(now) || expiresAt.isAfter(approval.expiresAt())) {
            return deniedPermit(run, now);
        }
        Integer existing = jdbc.query("SELECT count(*) FROM execution_permits WHERE run_id=? OR nonce_hash=?",
                rs -> rs.next() ? rs.getInt(1) : 0, runId, nonceHash);
        if (existing != 0) {
            return deniedPermit(run, now);
        }
        jdbc.update("INSERT INTO execution_permits (run_id, nonce_hash, parameter_hash, issued_at, expires_at, consumed_at) VALUES (?, ?, ?, ?, ?, ?)",
                runId, nonceHash, run.parameterHash(), timestamp(now), timestamp(expiresAt), timestamp(now));
        insertAudit(new AuditEvent("authorization.validated", run.contract().correlationId(), run.approvalId(),
                run.contract().operationId(), run.contract().workspaceId(), now, "PERMIT_ISSUED"));
        return new ExecutionPermit(runId, nonce, run.parameterHash(), expiresAt, true);
    }

    private ExecutionPermit deniedPermit(ExecutionRun run, Instant now) {
        insertAudit(new AuditEvent("execution.rejected", run.contract().correlationId(), run.approvalId(),
                run.contract().operationId(), run.contract().workspaceId(), now, "PERMIT_VALIDATION_FAILED"));
        return new ExecutionPermit(run.id(), null, run.parameterHash(), now, false);
    }

    @Override
    @Transactional
    public ExecutionRun markExecutionStarted(UUID runId, String nonceHash, Instant startedAt) {
        ExecutionRun run = readRunForUpdate(runId)
                .orElseThrow(() -> new IllegalArgumentException("Execution run not found"));
        boolean permitValid = jdbc.query("SELECT count(*) FROM execution_permits WHERE run_id=? AND nonce_hash=? AND expires_at>?",
                rs -> rs.next() && rs.getInt(1) == 1, runId, nonceHash, timestamp(startedAt));
        if (run.status() != ExecutionRun.Status.DISPATCHING || !permitValid) {
            throw new IllegalStateException("Execution run cannot start");
        }
        jdbc.update("UPDATE execution_runs SET status='RUNNING', started_at=? WHERE id=?",
                timestamp(startedAt), runId);
        insertAudit(new AuditEvent("execution.started", run.contract().correlationId(), run.approvalId(),
                run.contract().operationId(), run.contract().workspaceId(), startedAt, "RUNNING"));
        return readRun(runId).orElseThrow();
    }

    @Override
    @Transactional
    public ExecutionRun finishExecution(UUID runId, String nonceHash, ExecutionRun.Status status, Integer exitCode,
            String stdout, String stderr, Instant finishedAt) {
        if (status == ExecutionRun.Status.DISPATCHING || status == ExecutionRun.Status.RUNNING) {
            throw new IllegalArgumentException("Execution result must be terminal");
        }
        ExecutionRun run = readRunForUpdate(runId)
                .orElseThrow(() -> new IllegalArgumentException("Execution run not found"));
        boolean permitValid = jdbc.query("SELECT count(*) FROM execution_permits WHERE run_id=? AND nonce_hash=?",
                rs -> rs.next() && rs.getInt(1) == 1, runId, nonceHash);
        if (run.status() != ExecutionRun.Status.RUNNING || !permitValid) {
            throw new IllegalStateException("Execution run is already terminal or not started");
        }
        jdbc.update("UPDATE execution_runs SET status=?, finished_at=?, exit_code=?, stdout=?, stderr=? WHERE id=? AND status='RUNNING'",
                status.name(), timestamp(finishedAt), exitCode, bounded(stdout), bounded(stderr), runId);
        insertAudit(new AuditEvent("execution." + status.name().toLowerCase(java.util.Locale.ROOT),
                run.contract().correlationId(), run.approvalId(), run.contract().operationId(),
                run.contract().workspaceId(), finishedAt, status.name()));
        return readRun(runId).orElseThrow();
    }

    @Override
    @Transactional
    public ExecutionRun markExecutionIndeterminate(UUID runId, String reason, Instant at) {
        ExecutionRun run = readRunForUpdate(runId)
                .orElseThrow(() -> new IllegalArgumentException("Execution run not found"));
        if (run.status() == ExecutionRun.Status.SUCCEEDED || run.status() == ExecutionRun.Status.FAILED
                || run.status() == ExecutionRun.Status.REJECTED || run.status() == ExecutionRun.Status.TIMED_OUT
                || run.status() == ExecutionRun.Status.CANCELLED || run.status() == ExecutionRun.Status.INDETERMINATE) {
            return run;
        }
        jdbc.update("UPDATE execution_runs SET status='INDETERMINATE', finished_at=?, stderr=? WHERE id=?",
                timestamp(at), bounded(reason), runId);
        insertAudit(new AuditEvent("execution.indeterminate", run.contract().correlationId(), run.approvalId(),
                run.contract().operationId(), run.contract().workspaceId(), at, "INDETERMINATE"));
        return readRun(runId).orElseThrow();
    }

    @Override
    @Transactional
    public ExecutionRun rejectExecution(UUID runId, String reason, Instant at) {
        ExecutionRun run = readRunForUpdate(runId)
                .orElseThrow(() -> new IllegalArgumentException("Execution run not found"));
        if (run.status() != ExecutionRun.Status.DISPATCHING) {
            throw new IllegalStateException("Execution can no longer be rejected before start");
        }
        jdbc.update("UPDATE execution_runs SET status='REJECTED', finished_at=?, stderr=? WHERE id=? AND status='DISPATCHING'",
                timestamp(at), bounded(reason), runId);
        insertAudit(new AuditEvent("execution.rejected", run.contract().correlationId(), run.approvalId(),
                run.contract().operationId(), run.contract().workspaceId(), at, "REJECTED"));
        return readRun(runId).orElseThrow();
    }

    @Override
    @Transactional
    public void recordExecutionReplay(UUID approvalId, Instant at) {
        ExecutionRun run = findExecutionByApproval(approvalId).orElse(null);
        if (run == null) return;
        insertAudit(new AuditEvent("execution.rejected", run.contract().correlationId(), approvalId,
                run.contract().operationId(), run.contract().workspaceId(), at, "REPLAY"));
    }

    @Override
    @Transactional
    public void markOrphanedExecutionsIndeterminate(Instant at) {
        List<ExecutionRun> unfinished = jdbc.query(
                "SELECT * FROM execution_runs WHERE status IN ('DISPATCHING','RUNNING') FOR UPDATE",
                EXECUTION_RUN_MAPPER);
        for (ExecutionRun run : unfinished) {
            jdbc.update("UPDATE execution_runs SET status='INDETERMINATE', finished_at=?, stderr=? WHERE id=?",
                    timestamp(at), "Backend restarted while execution was in progress", run.id());
            insertAudit(new AuditEvent("execution.indeterminate", run.contract().correlationId(), run.approvalId(),
                    run.contract().operationId(), run.contract().workspaceId(), at, "BACKEND_RESTART"));
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ApprovalRecord> findApproval(UUID approvalId) {
        return jdbc.query("SELECT * FROM approvals WHERE id=?", APPROVAL_MAPPER, approvalId)
                .stream().findFirst();
    }

    private Optional<ApprovalRecord> selectForUpdate(UUID id) {
        return jdbc.query("SELECT * FROM approvals WHERE id=? FOR UPDATE", APPROVAL_MAPPER, id)
                .stream().findFirst();
    }

    private Optional<ExecutionRun> readRun(UUID id) {
        return jdbc.query("SELECT * FROM execution_runs WHERE id=?", EXECUTION_RUN_MAPPER, id).stream().findFirst();
    }

    private Optional<ExecutionRun> readRunForUpdate(UUID id) {
        return jdbc.query("SELECT * FROM execution_runs WHERE id=? FOR UPDATE", EXECUTION_RUN_MAPPER, id)
                .stream().findFirst();
    }

    private static final RowMapper<ExecutionRun> EXECUTION_RUN_MAPPER = (rs, row) -> {
        OperationContract contract = new OperationContract(rs.getString("operation_id"),
                rs.getString("operation_version"), rs.getString("workspace_id"),
                Path.of(rs.getString("workspace_root")), rs.getString("destination_relative_path"),
                rs.getString("content"), WritePolicy.valueOf(rs.getString("write_policy")),
                rs.getString("correlation_id"));
        return new ExecutionRun(rs.getObject("id", UUID.class), rs.getObject("approval_id", UUID.class),
                contract, rs.getString("parameter_hash").trim(),
                ExecutionRun.Status.valueOf(rs.getString("status")), rs.getTimestamp("created_at").toInstant(),
                instant(rs, "started_at"), instant(rs, "finished_at"),
                (Integer) rs.getObject("exit_code"), rs.getString("stdout"), rs.getString("stderr"));
    };

    private static String bounded(String value) {
        if (value == null) return "";
        return value.length() <= 8192 ? value : value.substring(0, 8192);
    }

    private void insertAudit(AuditEvent event) {
        String actorId = null;
        if (event.approvalId() != null
                && ("approval.granted".equals(event.type()) || "approval.denied".equals(event.type()))) {
            actorId = jdbc.query("SELECT decided_by FROM approvals WHERE id=?",
                    rs -> rs.next() ? rs.getString(1) : null, event.approvalId());
        }
        jdbc.update("""
                INSERT INTO audit_events (event_type, correlation_id, approval_id, operation_id,
                    workspace_id, occurred_at, outcome, actor_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, event.type(), event.correlationId(), event.approvalId(), event.operationId(),
                event.workspaceId(), timestamp(event.occurredAt()), event.outcome(), actorId);
    }

    private void auditFor(ApprovalRecord record, String type, Instant at, String outcome) {
        insertAudit(new AuditEvent(type, record.correlationId(), record.id(), record.contract().operationId(),
                record.contract().workspaceId(), at, outcome));
    }

    private static ApprovalRecord mapApproval(ResultSet rs, int row) throws SQLException {
        String operation = rs.getString("operation_id");
        String version = rs.getString("operation_version");
        String workspaceId = rs.getString("workspace_id");
        Path root = Path.of(rs.getString("workspace_root"));
        String relative = rs.getString("destination_relative_path");
        String content = rs.getString("content");
        WritePolicy writePolicy = WritePolicy.valueOf(rs.getString("write_policy"));
        String correlationId = rs.getString("correlation_id");
        OperationContract contract = new OperationContract(operation, version, workspaceId, root,
                relative, content, writePolicy, correlationId);
        ApprovalEffects effects = new ApprovalEffects(operation, version, workspaceId,
                contract.destination().toString(), content, writePolicy);
        return new ApprovalRecord(rs.getObject("id", UUID.class), correlationId, contract,
                rs.getString("parameter_hash").trim(), effects,
                rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("expires_at").toInstant(),
                ApprovalStatus.valueOf(rs.getString("status")), rs.getString("decided_by"),
                instant(rs, "decided_at"), instant(rs, "consumed_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static java.sql.Timestamp timestamp(Instant instant) {
        return instant == null ? null : java.sql.Timestamp.from(instant);
    }

    private static ApprovalRecord with(ApprovalRecord current, ApprovalStatus status,
            String actor, Instant decidedAt, Instant consumedAt) {
        return new ApprovalRecord(current.id(), current.correlationId(), current.contract(),
                current.parameterHash(), current.effects(), current.createdAt(), current.expiresAt(),
                status, actor, decidedAt, consumedAt);
    }
}
