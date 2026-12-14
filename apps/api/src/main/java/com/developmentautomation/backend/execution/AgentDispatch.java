package com.developmentautomation.backend.execution;

import com.developmentautomation.backend.authorization.ExecutionRun;
import com.developmentautomation.backend.authorization.OperationContract;
import java.util.UUID;

public record AgentDispatch(UUID runId, UUID approvalId, String correlationId,
        String operationId, String version, String workspaceId, String workspaceRoot,
        String destinationRelativePath, String content, String writePolicy,
        String parameterHash) {
    public static AgentDispatch from(ExecutionRun run) {
        OperationContract c = run.contract();
        return new AgentDispatch(run.id(), run.approvalId(), c.correlationId(), c.operationId(), c.version(),
                c.workspaceId(), c.workspaceRoot().toString(), c.destinationRelativePath(), c.content(),
                c.writePolicy().name(), run.parameterHash());
    }
}
