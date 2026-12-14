package com.developmentautomation.backend.execution;

import com.developmentautomation.backend.authorization.OperationContract;
import com.developmentautomation.backend.authorization.WritePolicy;
import java.nio.file.Path;
import java.util.UUID;

public record PermitRequest(UUID runId, String nonce, String correlationId, String operationId,
        String version, String workspaceId, String workspaceRoot, String destinationRelativePath,
        String content, String writePolicy, String parameterHash) {
    public OperationContract contract() {
        return new OperationContract(operationId, version, workspaceId, Path.of(workspaceRoot),
                destinationRelativePath, content, WritePolicy.valueOf(writePolicy), correlationId);
    }
}
