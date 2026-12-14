package com.developmentautomation.backend.authorization;

import java.time.Clock;
import java.util.UUID;

public final class AuthorizationService {
    private final PolicyEngine policy;
    private final ApprovalManager approvals;
    private final AuthorizationPersistence persistence;
    private final Clock clock;

    public AuthorizationService(PolicyEngine policy, ApprovalManager approvals,
            AuthorizationPersistence persistence, Clock clock) {
        this.policy = policy;
        this.approvals = approvals;
        this.persistence = persistence;
        this.clock = clock;
    }

    public AuthorizationResult submit(OperationRequest request) {
        try {
            PolicyDecision decision = policy.evaluate(request);
            var initialEvents = java.util.List.of(
                    new AuditEvent("request.received", request.correlationId(), null,
                            request.operationId(), request.workspaceId(), clock.instant(), "RECEIVED"),
                    new AuditEvent("policy.decided", request.correlationId(), null,
                            request.operationId(), request.workspaceId(), clock.instant(),
                            decision.classification().name()));

            if (decision.classification() == PolicyClassification.DENY) {
                persistence.appendAudit(initialEvents);
                return denied(decision.classification(), decision.reason());
            }
            OperationContract contract = decision.operation().orElseThrow();
            if (decision.classification() == PolicyClassification.REQUIRE_APPROVAL) {
                ApprovalRecord approval = approvals.request(contract, initialEvents);
                return new AuthorizationResult(decision.classification(),
                        AuthorizationResult.State.PENDING_APPROVAL, approval.id(),
                        approval.parameterHash(), approval.effects(), "Explicit human decision required");
            }
            return new AuthorizationResult(decision.classification(), AuthorizationResult.State.AUTHORIZED,
                    null, OperationParameterHash.calculate(contract), contract.effects(),
                    "Policy allowlisted this operation");
        } catch (RuntimeException persistenceOrDomainFailure) {
            return denied(PolicyClassification.DENY, "Authorization could not be safely persisted");
        }
    }

    public ApprovalRecord decide(UUID approvalId, boolean approved, String humanActorId) {
        return approvals.decide(approvalId, approved, humanActorId);
    }

    public AuthorizationResult consume(UUID approvalId, OperationRequest currentRequest) {
        PolicyDecision decision = policy.evaluate(currentRequest);
        if (decision.classification() != PolicyClassification.REQUIRE_APPROVAL
                || decision.operation().isEmpty()) {
            try {
                approvals.reject(approvalId, currentRequest, "Policy denied current operation");
            } catch (RuntimeException ignored) {
                // A failed audit/persistence operation never becomes authorization.
            }
            return denied(PolicyClassification.DENY, "Current operation is not authorized");
        }

        OperationContract contract = decision.operation().orElseThrow();
        try {
            AuthorizationPersistence.ConsumptionResult result = approvals.consume(approvalId, contract);
            if (result == AuthorizationPersistence.ConsumptionResult.CONSUMED) {
                return new AuthorizationResult(decision.classification(),
                        AuthorizationResult.State.CONSUMED, approvalId,
                        OperationParameterHash.calculate(contract), contract.effects(), "Authorization consumed");
            }
            return denied(PolicyClassification.DENY, "Authorization was rejected: " + result.name());
        } catch (RuntimeException persistenceFailure) {
            return denied(PolicyClassification.DENY, "Authorization could not be safely consumed");
        }
    }

    public AuthorizationPersistence.ExecutionStartResult consumeForExecution(UUID approvalId,
            OperationRequest currentRequest) {
        PolicyDecision decision = policy.evaluate(currentRequest);
        if (decision.classification() != PolicyClassification.REQUIRE_APPROVAL
                || decision.operation().isEmpty()) {
            try {
                approvals.reject(approvalId, currentRequest, "Policy denied execution request");
            } catch (RuntimeException ignored) {
                // Failed persistence never becomes authorization.
            }
            return new AuthorizationPersistence.ExecutionStartResult(
                    AuthorizationPersistence.ConsumptionResult.NOT_APPROVED, null);
        }
        OperationContract contract = decision.operation().orElseThrow();
        try {
            return persistence.consumeForExecution(approvalId, contract,
                    OperationParameterHash.calculate(contract), clock.instant());
        } catch (RuntimeException failure) {
            return new AuthorizationPersistence.ExecutionStartResult(
                    AuthorizationPersistence.ConsumptionResult.NOT_APPROVED, null);
        }
    }

    private static AuthorizationResult denied(PolicyClassification classification, String reason) {
        return new AuthorizationResult(classification, AuthorizationResult.State.DENIED,
                null, null, null, reason);
    }
}
