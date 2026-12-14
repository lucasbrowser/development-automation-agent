package com.developmentautomation.backend.execution;

import com.developmentautomation.backend.authorization.ExecutionRun;

public record AgentResult(ExecutionRun.Status status, Integer exitCode, String stdout, String stderr) { }
