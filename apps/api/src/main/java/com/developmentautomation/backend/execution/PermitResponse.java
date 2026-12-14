package com.developmentautomation.backend.execution;

import java.time.Instant;
import java.util.UUID;

public record PermitResponse(UUID runId, String nonce, String parameterHash, Instant expiresAt) { }
