package com.developmentautomation.backend.authorization;

public record ApprovalEffects(
        String operationId,
        String version,
        String workspaceId,
        String destination,
        String content,
        WritePolicy writePolicy) {
}
