package com.developmentautomation.backend.authorization;

public final class PolicyEngine {
    private final OperationCatalog catalog;

    public PolicyEngine(OperationCatalog catalog) {
        this.catalog = catalog;
    }

    public PolicyDecision evaluate(OperationRequest request) {
        try {
            OperationContract contract = catalog.resolve(request);
            return new PolicyDecision(PolicyClassification.REQUIRE_APPROVAL,
                    "Human approval is required for this operation", contract);
        } catch (RuntimeException ex) {
            return new PolicyDecision(PolicyClassification.DENY,
                    "Operation is invalid or not authorized", null);
        }
    }
}
