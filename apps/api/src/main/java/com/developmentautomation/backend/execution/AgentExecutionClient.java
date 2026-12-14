package com.developmentautomation.backend.execution;

import com.developmentautomation.backend.authorization.ExecutionRun;

public interface AgentExecutionClient {
    void dispatch(AgentDispatch dispatch);
}
