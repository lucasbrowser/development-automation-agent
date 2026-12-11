package com.developmentautomation.backend.persistence;

import com.developmentautomation.backend.authorization.ApprovalEffects;
import com.developmentautomation.backend.authorization.ApprovalRecord;
import com.developmentautomation.backend.authorization.ApprovalStatus;
import com.developmentautomation.backend.authorization.AuditEvent;
import com.developmentautomation.backend.authorization.AuthorizationPersistence;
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
    @Transactional(readOnly = true)
    public Optional<ApprovalRecord> findApproval(UUID approvalId) {
        return jdbc.query("SELECT * FROM approvals WHERE id=?", APPROVAL_MAPPER, approvalId)
                .stream().findFirst();
    }

    private Optional<ApprovalRecord> selectForUpdate(UUID id) {
        return jdbc.query("SELECT * FROM approvals WHERE id=? FOR UPDATE", APPROVAL_MAPPER, id)
                .stream().findFirst();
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
