package com.developmentautomation.backend.authorization;

import java.util.Map;
import java.util.Set;

public record OperationRequest(
        String operationId,
        String version,
        String workspaceId,
        String correlationId,
        Map<String, Object> arguments) {

    private static final Set<String> FIELDS = Set.of(
            "operationId", "version", "workspaceId", "correlationId", "arguments");

    public OperationRequest {
        operationId = required(operationId, "operationId");
        version = required(version, "version");
        workspaceId = required(workspaceId, "workspaceId");
        correlationId = required(correlationId, "correlationId");
        arguments = Map.copyOf(arguments == null ? Map.of() : arguments);
    }

    public static OperationRequest from(Map<String, ?> input) {
        if (input == null || !input.keySet().equals(FIELDS)) {
            throw new IllegalArgumentException("Operation request has missing or unexpected fields");
        }
        Object operationId = input.get("operationId");
        Object version = input.get("version");
        Object workspaceId = input.get("workspaceId");
        Object correlationId = input.get("correlationId");
        Object arguments = input.get("arguments");
        if (!(operationId instanceof String) || !(version instanceof String)
                || !(workspaceId instanceof String) || !(correlationId instanceof String)
                || !(arguments instanceof Map<?, ?> rawArguments)) {
            throw new IllegalArgumentException("Operation request fields have invalid types");
        }

        var typedArguments = new java.util.HashMap<String, Object>();
        for (var entry : rawArguments.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException("Operation argument names must be strings");
            }
            typedArguments.put(key, entry.getValue());
        }
        return new OperationRequest((String) operationId, (String) version, (String) workspaceId,
                (String) correlationId, typedArguments);
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }
}
