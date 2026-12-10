package com.developmentautomation.backend.authorization;

import com.developmentautomation.backend.workspace.Workspace;
import java.nio.file.Path;

public record OperationContract(
        String operationId,
        String version,
        String workspaceId,
        Path workspaceRoot,
        String destinationRelativePath,
        String content,
        WritePolicy writePolicy,
        String correlationId) {

    public Path destination() {
        return workspaceRoot.resolve(destinationRelativePath).normalize();
    }

    public ApprovalEffects effects() {
        return new ApprovalEffects(operationId, version, workspaceId,
                destination().toString(), content, writePolicy);
    }

    public static OperationContract demoFile(Workspace workspace, String correlationId) {
        return new OperationContract(
                OperationCatalog.DEMO_OPERATION_ID,
                OperationCatalog.VERSION,
                workspace.id(),
                workspace.canonicalRoot(),
                OperationCatalog.DEMO_DESTINATION,
                OperationCatalog.DEMO_CONTENT,
                WritePolicy.CREATE_NEW_ONLY,
                correlationId);
    }
}
