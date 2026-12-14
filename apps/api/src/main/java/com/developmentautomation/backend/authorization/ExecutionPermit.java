package com.developmentautomation.backend.authorization;

import java.time.Instant;
import java.util.UUID;

public record ExecutionPermit(UUID runId, String nonce, String parameterHash, Instant expiresAt, boolean granted) { }
