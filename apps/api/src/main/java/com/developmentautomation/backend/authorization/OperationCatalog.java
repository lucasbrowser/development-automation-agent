package com.developmentautomation.backend.authorization;

import com.developmentautomation.backend.workspace.Workspace;
import com.developmentautomation.backend.workspace.WorkspaceRegistry;
import java.util.Optional;

public final class OperationCatalog {
    public static final String DEMO_OPERATION_ID = "workspace.create_demo_file";
    public static final String VERSION = "1";
    public static final String DEMO_DESTINATION = ".mvp-t02-demo.txt";
    public static final String DEMO_CONTENT = "Development Automation Agent demo file.\n";

    private final WorkspaceRegistry workspaces;

    public OperationCatalog(WorkspaceRegistry workspaces) {
        this.workspaces = workspaces;
    }

    public OperationContract resolve(OperationRequest request) {
        if (!DEMO_OPERATION_ID.equals(request.operationId()) || !VERSION.equals(request.version())) {
            throw new IllegalArgumentException("Unknown operation or version");
        }
        if (!request.arguments().isEmpty()) {
            throw new IllegalArgumentException("This operation does not accept arguments");
        }

        Optional<Workspace> workspace = workspaces.findActive(request.workspaceId());
        if (workspace.isEmpty() || !workspace.get().active()) {
            throw new IllegalArgumentException("Workspace is not authorized");
        }
        OperationContract contract = OperationContract.demoFile(workspace.get(), request.correlationId());
        if (!contract.destination().startsWith(contract.workspaceRoot())
                || contract.destination().equals(contract.workspaceRoot())) {
            throw new IllegalArgumentException("Operation destination is outside the workspace");
        }
        return contract;
    }
}
