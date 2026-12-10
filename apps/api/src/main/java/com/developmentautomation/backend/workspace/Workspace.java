package com.developmentautomation.backend.workspace;

import java.nio.file.Path;

public record Workspace(String id, Path canonicalRoot, boolean active) {
    public Workspace {
        if (id == null || id.isBlank() || canonicalRoot == null || !canonicalRoot.isAbsolute()) {
            throw new IllegalArgumentException("Workspace must have an id and an absolute root");
        }
        canonicalRoot = canonicalRoot.normalize();
    }
}
