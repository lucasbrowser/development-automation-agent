package com.developmentautomation.backend.http;

import com.developmentautomation.backend.authorization.ApprovalRecord;
import com.developmentautomation.backend.authorization.ApprovalEffects;
import com.developmentautomation.backend.authorization.AuthorizationPersistence;
import com.developmentautomation.backend.authorization.AuthorizationResult;
import com.developmentautomation.backend.authorization.AuthorizationService;
import com.developmentautomation.backend.authorization.OperationRequest;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/operations")
public class OperationController {
    private final AuthorizationService service;
    private final AuthorizationPersistence persistence;

    public OperationController(AuthorizationService service, AuthorizationPersistence persistence) {
        this.service = service;
        this.persistence = persistence;
    }

    @PostMapping
    public ResponseEntity<OperationView> submit(@RequestBody OperationRequest request) {
        AuthorizationResult result = service.submit(request);
        if (result.state() != AuthorizationResult.State.PENDING_APPROVAL) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Operation was not authorized");
        }
        ApprovalRecord record = persistence.findApproval(result.approvalId()).orElseThrow();
        return ResponseEntity.status(HttpStatus.CREATED).body(OperationView.from(record));
    }

    @GetMapping("/{id}")
    public OperationView get(@PathVariable("id") UUID id) {
        return OperationView.from(find(id));
    }

    @PostMapping("/{id}/approve")
    public OperationView approve(@PathVariable("id") UUID id, Authentication authentication) {
        return OperationView.from(service.decide(id, true, authenticatedActor(authentication)));
    }

    @PostMapping("/{id}/reject")
    public OperationView reject(@PathVariable("id") UUID id, Authentication authentication) {
        return OperationView.from(service.decide(id, false, authenticatedActor(authentication)));
    }

    private ApprovalRecord find(UUID id) {
        return persistence.findApproval(id).orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Operation request not found"));
    }

    private static String authenticatedActor(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return authentication.getName();
    }

    public record OperationView(UUID id, String correlationId, String operationId,
            String workspaceId, String status, String parameterHash, Instant createdAt,
            Instant expiresAt, String decidedBy, Instant decidedAt, ApprovalEffects effects) {
        static OperationView from(ApprovalRecord record) {
            return new OperationView(record.id(), record.correlationId(), record.contract().operationId(),
                    record.contract().workspaceId(), record.status().name(), record.parameterHash(),
                    record.createdAt(), record.expiresAt(), record.decidedBy(), record.decidedAt(), record.effects());
        }
    }
}
