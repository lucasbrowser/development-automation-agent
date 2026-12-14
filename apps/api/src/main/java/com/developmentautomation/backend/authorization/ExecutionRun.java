package com.developmentautomation.backend.authorization;

import java.time.Instant;
import java.util.UUID;

public record ExecutionRun(UUID id, UUID approvalId, OperationContract contract,
        String parameterHash, Status status, Instant createdAt, Instant startedAt,
        Instant finishedAt, Integer exitCode, String stdout, String stderr) {
    public enum Status {
        DISPATCHING, RUNNING, SUCCEEDED, FAILED, REJECTED, TIMED_OUT, CANCELLED, INDETERMINATE
    }
}
