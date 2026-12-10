package com.developmentautomation.backend.authorization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.developmentautomation.backend.workspace.Workspace;
import com.developmentautomation.backend.workspace.WorkspaceRegistry;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AuthorizationServiceTest {
    @TempDir
    Path root;

    private MutableClock clock;
    private InMemoryAuthorizationPersistence persistence;
    private WorkspaceRegistry registry;
    private AuthorizationService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-10T12:00:00Z"));
        persistence = new InMemoryAuthorizationPersistence();
        registry = id -> "workspace-1".equals(id)
                ? Optional.of(new Workspace(id, root, true)) : Optional.empty();
        var catalog = new OperationCatalog(registry);
        var policy = new PolicyEngine(catalog);
        var manager = new ApprovalManager(persistence, clock, Duration.ofMinutes(5));
        service = new AuthorizationService(policy, manager, persistence, clock);
    }

    @Test
    void knownOperationRequiresApprovalAndShowsFixedEffects() {
        AuthorizationResult result = service.submit(request());

        assertEquals(PolicyClassification.REQUIRE_APPROVAL, result.classification());
        assertEquals(AuthorizationResult.State.PENDING_APPROVAL, result.state());
        assertNotNull(result.approvalId());
        assertEquals(root.resolve(OperationCatalog.DEMO_DESTINATION).toString(), result.effects().destination());
        assertEquals(OperationCatalog.DEMO_CONTENT, result.effects().content());
        assertEquals(WritePolicy.CREATE_NEW_ONLY, result.effects().writePolicy());
    }

    @Test
    void unknownOperationIsDenied() {
        var result = service.submit(new OperationRequest("unknown.op", "1", "workspace-1", "corr-2", Map.of()));

        assertEquals(PolicyClassification.DENY, result.classification());
        assertEquals(AuthorizationResult.State.DENIED, result.state());
    }

    @Test
    void inactiveOrUnregisteredWorkspaceIsDenied() {
        var result = service.submit(new OperationRequest(
                OperationCatalog.DEMO_OPERATION_ID, "1", "outside", "corr-3", Map.of()));

        assertEquals(AuthorizationResult.State.DENIED, result.state());

        WorkspaceRegistry inactiveRegistry = id -> Optional.of(new Workspace(id, root, false));
        var inactiveService = new AuthorizationService(
                new PolicyEngine(new OperationCatalog(inactiveRegistry)),
                new ApprovalManager(persistence, clock, Duration.ofMinutes(5)), persistence, clock);
        assertEquals(AuthorizationResult.State.DENIED, inactiveService.submit(request()).state());
    }

    @Test
    void extraArgumentsAndTopLevelFieldsAreRejected() {
        var invalidArguments = new OperationRequest(
                OperationCatalog.DEMO_OPERATION_ID, "1", "workspace-1", "corr-4", Map.of("path", "elsewhere"));
        assertEquals(AuthorizationResult.State.DENIED, service.submit(invalidArguments).state());

        var fields = new java.util.HashMap<String, Object>(requestMap());
        fields.put("shellCommand", "forbidden");
        assertThrows(IllegalArgumentException.class, () -> OperationRequest.from(fields));
    }

    @Test
    void explicitHumanApprovalAllowsOneConsumption() {
        UUID id = pendingApproval().approvalId();
        var decision = service.decide(id, true, "human-user-1");

        assertEquals(ApprovalStatus.APPROVED, decision.status());
        assertEquals(AuthorizationResult.State.CONSUMED, service.consume(id, request()).state());
    }

    @Test
    void explicitHumanRejectionIsRespected() {
        UUID id = pendingApproval().approvalId();
        assertEquals(ApprovalStatus.DENIED, service.decide(id, false, "human-user-1").status());
        assertEquals(AuthorizationResult.State.DENIED, service.consume(id, request()).state());
    }

    @Test
    void expiredApprovalCannotBeApprovedOrConsumed() {
        UUID id = pendingApproval().approvalId();
        clock.advance(Duration.ofMinutes(6));

        assertEquals(ApprovalStatus.EXPIRED, service.decide(id, true, "human-user-1").status());
        assertEquals(AuthorizationResult.State.DENIED, service.consume(id, request()).state());
    }

    @Test
    void approvedAuthorizationExpiresBeforeConsumption() {
        UUID id = pendingApproval().approvalId();
        service.decide(id, true, "human-user-1");
        clock.advance(Duration.ofMinutes(6));

        assertEquals(AuthorizationResult.State.DENIED, service.consume(id, request()).state());
        assertEquals(ApprovalStatus.EXPIRED, persistence.findApproval(id).orElseThrow().status());
    }

    @Test
    void replayIsRejected() {
        UUID id = pendingApproval().approvalId();
        service.decide(id, true, "human-user-1");

        assertEquals(AuthorizationResult.State.CONSUMED, service.consume(id, request()).state());
        assertEquals(AuthorizationResult.State.DENIED, service.consume(id, request()).state());
    }

    @Test
    void changedEffectiveParametersInvalidateApproval() {
        UUID id = pendingApproval().approvalId();
        service.decide(id, true, "human-user-1");
        WorkspaceRegistry changedRoot = workspaceId -> Optional.of(
                new Workspace(workspaceId, root.resolve("different-root"), true));
        var changedService = new AuthorizationService(
                new PolicyEngine(new OperationCatalog(changedRoot)),
                new ApprovalManager(persistence, clock, Duration.ofMinutes(5)), persistence, clock);

        assertEquals(AuthorizationResult.State.DENIED, changedService.consume(id, request()).state());
        assertEquals(ApprovalStatus.REJECTED, persistence.findApproval(id).orElseThrow().status());
    }

    @Test
    void policyMismatchInvalidatesExistingUnusedApproval() {
        UUID id = pendingApproval().approvalId();
        service.decide(id, true, "human-user-1");
        OperationRequest altered = new OperationRequest(
                OperationCatalog.DEMO_OPERATION_ID, "2", "workspace-1", "corr-1", Map.of());

        assertEquals(AuthorizationResult.State.DENIED, service.consume(id, altered).state());
        assertEquals(ApprovalStatus.REJECTED, persistence.findApproval(id).orElseThrow().status());
    }

    @Test
    void concurrentConsumptionHasExactlyOneSuccess() throws Exception {
        UUID id = pendingApproval().approvalId();
        service.decide(id, true, "human-user-1");
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var successes = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(2)) {
            for (int i = 0; i < 2; i++) {
                pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    if (service.consume(id, request()).state() == AuthorizationResult.State.CONSUMED) {
                        successes.incrementAndGet();
                    }
                    return null;
                });
            }
            assertTrue(ready.await(2, TimeUnit.SECONDS));
            start.countDown();
        }
        assertEquals(1, successes.get());
    }

    @Test
    void auditEventsStayCorrelatedAndContainRequiredTransitions() {
        UUID id = pendingApproval().approvalId();
        service.decide(id, true, "human-user-1");
        service.consume(id, request());
        List<AuditEvent> events = persistence.auditEvents();

        assertTrue(events.stream().anyMatch(e -> e.type().equals("request.received")));
        assertTrue(events.stream().anyMatch(e -> e.type().equals("policy.decided")));
        assertTrue(events.stream().anyMatch(e -> e.type().equals("approval.requested")));
        assertTrue(events.stream().anyMatch(e -> e.type().equals("approval.granted")));
        assertTrue(events.stream().anyMatch(e -> e.type().equals("authorization.consumed")));
        assertTrue(events.stream().allMatch(e -> "corr-1".equals(e.correlationId())));
        assertFalse(events.stream().anyMatch(e -> e.outcome() != null && e.outcome().contains("token")));
    }

    @Test
    void persistenceFailureNeverReturnsAnApproval() {
        persistence.failNextWrite();

        AuthorizationResult result = service.submit(request());

        assertEquals(AuthorizationResult.State.DENIED, result.state());
        assertTrue(result.approval().isEmpty());
    }

    @Test
    void failedConsumptionPersistenceDoesNotAuthorize() {
        UUID id = pendingApproval().approvalId();
        service.decide(id, true, "human-user-1");
        persistence.failNextWrite();

        assertEquals(AuthorizationResult.State.DENIED, service.consume(id, request()).state());
        assertEquals(ApprovalStatus.APPROVED, persistence.findApproval(id).orElseThrow().status());
    }

    @Test
    void humanActorMustBeExplicit() {
        UUID id = pendingApproval().approvalId();
        assertThrows(IllegalArgumentException.class, () -> service.decide(id, true, " "));
        assertEquals(ApprovalStatus.PENDING, persistence.findApproval(id).orElseThrow().status());
    }

    private AuthorizationResult pendingApproval() {
        AuthorizationResult result = service.submit(request());
        assertEquals(AuthorizationResult.State.PENDING_APPROVAL, result.state());
        return result;
    }

    private static OperationRequest request() {
        return new OperationRequest(OperationCatalog.DEMO_OPERATION_ID,
                OperationCatalog.VERSION, "workspace-1", "corr-1", Map.of());
    }

    private static Map<String, Object> requestMap() {
        return Map.of("operationId", OperationCatalog.DEMO_OPERATION_ID,
                "version", OperationCatalog.VERSION,
                "workspaceId", "workspace-1",
                "correlationId", "corr-1",
                "arguments", Map.of());
    }
}
