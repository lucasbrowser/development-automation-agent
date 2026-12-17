package com.developmentautomation.backend.execution;

import com.developmentautomation.backend.authorization.AuthorizationPersistence;
import com.developmentautomation.backend.authorization.ExecutionPermit;
import com.developmentautomation.backend.authorization.ExecutionRun;
import com.developmentautomation.backend.authorization.OperationCatalog;
import com.developmentautomation.backend.authorization.OperationRequest;
import com.developmentautomation.backend.authorization.PolicyClassification;
import com.developmentautomation.backend.authorization.PolicyEngine;
import com.developmentautomation.backend.workspace.WorkspaceRegistry;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/internal/agent")
public final class AgentCallbackController {
    private final AuthorizationPersistence persistence;
    private final PolicyEngine policy;
    private final Clock clock;

    public AgentCallbackController(AuthorizationPersistence persistence,
            WorkspaceRegistry workspaces, Clock clock) {
        this.persistence = persistence;
        this.policy = new PolicyEngine(new OperationCatalog(workspaces));
        this.clock = clock;
    }

    @PostMapping("/execution-permits")
    public PermitResponse permit(@RequestBody PermitRequest request) {
        if (request.nonce() == null || !request.nonce().matches("[A-Za-z0-9_-]{43}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        var submitted = new OperationRequest(request.operationId(), request.version(), request.workspaceId(),
                request.correlationId(), Map.of());
        var decision = policy.evaluate(submitted);
        if (decision.classification() != PolicyClassification.REQUIRE_APPROVAL
                || decision.operation().isEmpty()
                || !decision.operation().orElseThrow().equals(request.contract())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        var now = clock.instant();
        try {
            ExecutionPermit permit = persistence.grantExecutionPermit(request.runId(), request.nonce(),
                    sha256(request.nonce()), request.contract(), request.parameterHash(), now,
                    now.plus(Duration.ofSeconds(30)));
            if (!permit.granted()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            return new PermitResponse(permit.runId(), permit.nonce(), permit.parameterHash(), permit.expiresAt());
        } catch (RuntimeException rejected) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    @PostMapping("/executions/{runId}/started")
    public void started(@PathVariable("runId") UUID runId, @RequestBody NonceBody body) {
        try {
            persistence.markExecutionStarted(runId, sha256(body.nonce()), clock.instant());
        } catch (RuntimeException rejected) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }

    @PostMapping("/executions/{runId}/rejected")
    public ExecutionRun rejected(@PathVariable("runId") UUID runId, @RequestBody RejectionBody body) {
        if (!java.util.Set.of("OPERATION_INVALID", "WORKSPACE_MISMATCH", "DESTINATION_EXISTS",
                "EXECUTOR_UNAVAILABLE").contains(body.reason())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        try {
            return persistence.rejectExecution(runId, body.reason(), clock.instant());
        } catch (RuntimeException rejected) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }

    @PostMapping("/executions/{runId}/result")
    public ExecutionRun result(@PathVariable("runId") UUID runId, @RequestBody ResultBody body) {
        ExecutionRun current = persistence.findExecution(runId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!MessageDigest.isEqual(current.parameterHash().getBytes(StandardCharsets.US_ASCII),
                body.parameterHash().getBytes(StandardCharsets.US_ASCII))
                || body.stdout().length() > 8192 || body.stderr().length() > 8192
                || body.status() == ExecutionRun.Status.DISPATCHING || body.status() == ExecutionRun.Status.RUNNING) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        try {
            return persistence.finishExecution(runId, sha256(body.nonce()), body.status(), body.exitCode(),
                    body.stdout(), body.stderr(), clock.instant());
        } catch (RuntimeException rejected) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }

    private static String sha256(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_-]{43}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    public record NonceBody(String nonce) { }
    public record RejectionBody(String reason) { }
    public record ResultBody(String nonce, String parameterHash, ExecutionRun.Status status,
            Integer exitCode, String stdout, String stderr) { }
}
