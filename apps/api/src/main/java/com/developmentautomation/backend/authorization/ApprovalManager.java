package com.developmentautomation.backend.authorization;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

public final class ApprovalManager {
    private final AuthorizationPersistence persistence;
    private final Clock clock;
    private final Duration lifetime;

    public ApprovalManager(AuthorizationPersistence persistence, Clock clock, Duration lifetime) {
        if (lifetime == null || lifetime.isZero() || lifetime.isNegative()) {
            throw new IllegalArgumentException("Approval lifetime must be positive");
        }
        this.persistence = persistence;
        this.clock = clock;
        this.lifetime = lifetime;
    }

    public ApprovalRecord request(OperationContract contract) {
        return request(contract, java.util.List.of());
    }

    public ApprovalRecord request(OperationContract contract, java.util.List<AuditEvent> initialEvents) {
        Instant now = clock.instant();
        UUID id = UUID.randomUUID();
        String hash = OperationParameterHash.calculate(contract);
        var record = new ApprovalRecord(id, contract.correlationId(), contract, hash,
                contract.effects(), now, now.plus(lifetime), ApprovalStatus.PENDING,
                null, null, null);
        var events = new java.util.ArrayList<>(initialEvents);
        events.add(event("approval.requested", contract, id, now, "PENDING"));
        return persistence.createPending(record, java.util.List.copyOf(events));
    }

    public ApprovalRecord decide(UUID approvalId, boolean approved, String actorId) {
        if (actorId == null || actorId.isBlank()) {
            throw new IllegalArgumentException("A human actor is required");
        }
        Instant now = clock.instant();
        ApprovalRecord existing = persistence.findApproval(approvalId)
                .orElseThrow(() -> new IllegalArgumentException("Approval does not exist"));
        return persistence.recordHumanDecision(approvalId, approved, actorId, now,
                event(approved ? "approval.granted" : "approval.denied", existing.contract(),
                        approvalId, now, approved ? "APPROVED" : "DENIED"));
    }

    public AuthorizationPersistence.ConsumptionResult consume(UUID approvalId,
            OperationContract currentContract) {
        return persistence.consumeOnce(approvalId, OperationParameterHash.calculate(currentContract),
                clock.instant(), currentContract.correlationId());
    }

    public void reject(UUID approvalId, OperationRequest request, String reason) {
        persistence.recordRejectedAuthorization(approvalId, request.correlationId(),
                request.operationId(), request.workspaceId(), clock.instant(), reason);
    }

    private static AuditEvent event(String type, OperationContract contract,
            UUID approvalId, Instant when, String outcome) {
        return new AuditEvent(type, contract.correlationId(), approvalId,
                contract.operationId(), contract.workspaceId(), when, outcome);
    }
}
