package com.developmentautomation.backend.workspace;

import java.util.Optional;

public interface WorkspaceRegistry {
    Optional<Workspace> findActive(String workspaceId);
}
