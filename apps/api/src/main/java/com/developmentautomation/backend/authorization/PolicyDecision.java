package com.developmentautomation.backend.authorization;

import java.util.Optional;

public record PolicyDecision(
        PolicyClassification classification,
        String reason,
        OperationContract contract) {

    public Optional<OperationContract> operation() {
        return Optional.ofNullable(contract);
    }
}
