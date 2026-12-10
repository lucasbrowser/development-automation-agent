package com.developmentautomation.backend.authorization;

import java.util.Optional;
import java.util.UUID;

public record AuthorizationResult(
        PolicyClassification classification,
        State state,
        UUID approvalId,
        String parameterHash,
        ApprovalEffects effects,
        String reason) {

    public Optional<UUID> approval() {
        return Optional.ofNullable(approvalId);
    }

    public enum State {
        DENIED,
        PENDING_APPROVAL,
        AUTHORIZED,
        CONSUMED
    }
}
