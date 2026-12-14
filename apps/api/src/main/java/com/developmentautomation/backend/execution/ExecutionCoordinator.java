package com.developmentautomation.backend.execution;

import com.developmentautomation.backend.authorization.AuthorizationPersistence;
import com.developmentautomation.backend.authorization.AuthorizationService;
import com.developmentautomation.backend.authorization.ExecutionRun;
import com.developmentautomation.backend.authorization.OperationRequest;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public final class ExecutionCoordinator {
    private final AuthorizationService authorization;
    private final AuthorizationPersistence persistence;
    private final AgentExecutionClient agent;
    private final Clock clock;

    public ExecutionCoordinator(AuthorizationService authorization, AuthorizationPersistence persistence,
            AgentExecutionClient agent, Clock clock) {
        this.authorization = authorization;
        this.persistence = persistence;
        this.agent = agent;
        this.clock = clock;
    }

    public ExecutionRun execute(UUID approvalId, OperationRequest request) {
        var existing = persistence.findExecutionByApproval(approvalId);
        if (existing.isPresent()) {
            persistence.recordExecutionReplay(approvalId, clock.instant());
            return existing.get();
        }

        var start = authorization.consumeForExecution(approvalId, request);
        if (start.result() != AuthorizationPersistence.ConsumptionResult.CONSUMED || start.run() == null) {
            var replay = persistence.findExecutionByApproval(approvalId);
            if (replay.isPresent()) {
                persistence.recordExecutionReplay(approvalId, clock.instant());
                return replay.get();
            }
            throw new IllegalStateException("Execution authorization was denied");
        }

        try {
            agent.dispatch(AgentDispatch.from(start.run()));
        } catch (RuntimeException dispatchFailure) {
            return persistence.markExecutionIndeterminate(start.run().id(),
                    "Agent dispatch outcome is unknown", clock.instant());
        }
        return persistence.findExecutionByApproval(approvalId)
                .orElseGet(() -> persistence.markExecutionIndeterminate(start.run().id(),
                        "Agent returned without a persisted result", clock.instant()));
    }
}
