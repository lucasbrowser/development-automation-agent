package com.developmentautomation.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.developmentautomation.backend.authorization.ApprovalRecord;
import com.developmentautomation.backend.authorization.ApprovalStatus;
import com.developmentautomation.backend.authorization.AuditEvent;
import com.developmentautomation.backend.authorization.AuthorizationPersistence;
import com.developmentautomation.backend.authorization.AuthorizationService;
import com.developmentautomation.backend.authorization.OperationCatalog;
import com.developmentautomation.backend.authorization.OperationContract;
import com.developmentautomation.backend.authorization.OperationParameterHash;
import com.developmentautomation.backend.authorization.OperationRequest;
import com.developmentautomation.backend.persistence.PostgresAuthorizationPersistence;
import com.developmentautomation.backend.workspace.Workspace;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@EnabledIfSystemProperty(named = "runPostgresIntegrationTests", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PostgresApiIntegrationTest {
    private static final String TOKEN = "integration-test-token-0123456789-abcdefghijklmnopqrstuvwxyz";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("debug", () -> false);
        registry.add("logging.level.root", () -> "ERROR");
        registry.add("spring.datasource.url", () -> "jdbc:postgresql://127.0.0.1:5433/development_automation_it");
        registry.add("spring.datasource.username", () -> "integration");
        registry.add("spring.datasource.password", () -> "");
        registry.add("app.installation-token", () -> TOKEN);
        registry.add("app.workspace-id", () -> "default");
        registry.add("app.workspace-root", () -> Path.of(System.getProperty("user.dir")).toAbsolutePath().toString());
    }

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    AuthorizationPersistence persistence;
    @Autowired
    AuthorizationService service;
    @Autowired
    Clock clock;
    private HttpClient client;

    @BeforeEach
    void setUp() {
        client = HttpClient.newHttpClient();
        jdbc.update("DELETE FROM audit_events");
        jdbc.update("DELETE FROM approvals");
    }

    @Test
    void apiPersistsRequestsAndReturnsTheirState() throws Exception {
        HttpResponse<String> created = call("POST", "/api/operations", requestJson("persist"), TOKEN);
        assertEquals(201, created.statusCode());
        UUID id = UUID.fromString(jsonField(created.body(), "id"));
        assertEquals("PENDING", jsonField(created.body(), "status"));

        HttpResponse<String> found = call("GET", "/api/operations/" + id, null, TOKEN);
        assertEquals(200, found.statusCode(), found.body());
        assertEquals(id.toString(), jsonField(found.body(), "id"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE correlation_id='persist'", Integer.class))
                .isEqualTo(3);
    }

    @Test
    void approvalAndRejectionUseAuthenticatedInstallationIdentity() throws Exception {
        UUID approvedId = submit("approve");
        HttpResponse<String> approved = call("POST", "/api/operations/" + approvedId + "/approve", "{}", TOKEN);
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals("APPROVED", jsonField(approved.body(), "status"));
        assertEquals("local-installation", jdbc.queryForObject(
                "SELECT decided_by FROM approvals WHERE id=?", String.class, approvedId));
        assertEquals("local-installation", jdbc.queryForObject(
                "SELECT actor_id FROM audit_events WHERE approval_id=? AND event_type='approval.granted'",
                String.class, approvedId));

        UUID rejectedId = submit("reject");
        HttpResponse<String> rejected = call("POST", "/api/operations/" + rejectedId + "/reject", "{}", TOKEN);
        assertEquals(200, rejected.statusCode());
        assertEquals("DENIED", jsonField(rejected.body(), "status"));
    }

    @Test
    void unauthenticatedRequestIsRejectedAndUnknownFieldsAreRejected() throws Exception {
        assertEquals(401, call("POST", "/api/operations", requestJson("unauth"), null).statusCode());
        assertEquals(400, call("POST", "/api/operations", requestJson("extra")
                .replace("\"arguments\":{}", "\"arguments\":{},\"approverId\":\"attacker\""), TOKEN).statusCode());
    }

    @Test
    void persistedExpiryPreventsApproval() throws Exception {
        UUID id = submit("expiry");
        jdbc.update("UPDATE approvals SET created_at=?, expires_at=? WHERE id=?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(120)),
                java.sql.Timestamp.from(Instant.now().minusSeconds(1)), id);
        HttpResponse<String> response = call("POST", "/api/operations/" + id + "/approve", "{}", TOKEN);
        assertEquals(200, response.statusCode());
        assertEquals("EXPIRED", jsonField(response.body(), "status"));
    }

    @Test
    void concurrentPostgresConsumptionHasOneWinnerAndAuditIsAtomic() throws Exception {
        UUID id = createApproved("concurrent");
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var winners = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(2)) {
            for (int i = 0; i < 2; i++) {
                pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    if (service.consume(id, operationRequest("concurrent")).state()
                            == com.developmentautomation.backend.authorization.AuthorizationResult.State.CONSUMED) {
                        winners.incrementAndGet();
                    }
                    return null;
                });
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
        }
        assertEquals(1, winners.get());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE approval_id=? AND event_type='authorization.consumed'", Integer.class, id));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE approval_id=? AND outcome='REPLAY'", Integer.class, id));
    }

    @Test
    void replayRemainsBlockedAfterBackendRestart() {
        UUID id = createApproved("restart");
        assertEquals(com.developmentautomation.backend.authorization.AuthorizationResult.State.CONSUMED,
                service.consume(id, operationRequest("restart")).state());
        try (var restarted = new SpringApplicationBuilder(BackendApplication.class)
                .web(WebApplicationType.SERVLET)
                .run("--spring.datasource.url=jdbc:postgresql://127.0.0.1:5433/development_automation_it",
                        "--spring.datasource.username=integration", "--spring.datasource.password=",
                        "--app.installation-token=" + TOKEN, "--app.workspace-id=default",
                        "--app.workspace-root=" + System.getProperty("user.dir"), "--server.address=127.0.0.1",
                        "--server.port=0", "--debug=false")) {
            AuthorizationService restartedService = restarted.getBean(AuthorizationService.class);
            assertEquals(com.developmentautomation.backend.authorization.AuthorizationResult.State.DENIED,
                    restartedService.consume(id, operationRequest("restart")).state());
            AuthorizationPersistence restartedPersistence = restarted.getBean(AuthorizationPersistence.class);
            assertEquals(ApprovalStatus.CONSUMED, restartedPersistence.findApproval(id).orElseThrow().status());
        }
    }

    @Test
    void persistenceFailureRollsBackApprovalAndAuditAndExistingRowsRecover() throws Exception {
        OperationContract contract = contract("rollback");
        Instant now = clock.instant();
        UUID id = UUID.randomUUID();
        ApprovalRecord record = record(id, contract, now);
        AuditEvent invalid = new AuditEvent("approval.requested", "rollback", id,
                contract.operationId(), contract.workspaceId(), now, null);
        assertThrows(RuntimeException.class, () -> persistence.createPending(record, List.of(invalid)));
        assertThat(persistence.findApproval(id)).isEmpty();
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE correlation_id='rollback'", Integer.class));

        UUID recoveredId = submit("recover");
        var restarted = new PostgresAuthorizationPersistence(jdbc);
        assertEquals(ApprovalStatus.PENDING, restarted.findApproval(recoveredId).orElseThrow().status());
    }

    private UUID submit(String correlation) throws Exception {
        var response = call("POST", "/api/operations", requestJson(correlation), TOKEN);
        assertEquals(201, response.statusCode());
        return UUID.fromString(jsonField(response.body(), "id"));
    }

    private UUID createApproved(String correlation) {
        OperationContract contract = contract(correlation);
        Instant now = clock.instant();
        UUID id = UUID.randomUUID();
        ApprovalRecord record = record(id, contract, now);
        persistence.createPending(record, List.of(new AuditEvent("approval.requested", correlation,
                id, contract.operationId(), contract.workspaceId(), now, "PENDING")));
        persistence.recordHumanDecision(id, true, "test-principal", now,
                new AuditEvent("approval.granted", correlation, id, contract.operationId(),
                        contract.workspaceId(), now, "APPROVED"));
        return id;
    }

    private ApprovalRecord record(UUID id, OperationContract contract, Instant now) {
        var effects = contract.effects();
        return new ApprovalRecord(id, contract.correlationId(), contract,
                OperationParameterHash.calculate(contract), effects, now, now.plus(Duration.ofMinutes(10)),
                ApprovalStatus.PENDING, null, null, null);
    }

    private OperationContract contract(String correlation) {
        return OperationContract.demoFile(new Workspace("default", Path.of(System.getProperty("user.dir")).toAbsolutePath(), true), correlation);
    }

    private String hashFor(String correlation) {
        return OperationParameterHash.calculate(contract(correlation));
    }

    private OperationRequest operationRequest(String correlation) {
        return new OperationRequest(OperationCatalog.DEMO_OPERATION_ID, OperationCatalog.VERSION,
                "default", correlation, Map.of());
    }

    private static String requestJson(String correlation) {
        return "{\"operationId\":\"workspace.create_demo_file\",\"version\":\"1\","
                + "\"workspaceId\":\"default\",\"correlationId\":\"" + correlation
                + "\",\"arguments\":{}}";
    }

    private HttpResponse<String> call(String method, String path, String body, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body));
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String jsonField(String json, String key) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readTree(json).get(key).asText();
        } catch (Exception ex) {
            throw new IllegalStateException("Test response missing JSON field " + key, ex);
        }
    }
}
