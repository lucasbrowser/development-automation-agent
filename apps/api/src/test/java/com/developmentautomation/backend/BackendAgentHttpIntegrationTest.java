package com.developmentautomation.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@EnabledIfSystemProperty(named = "runPostgresIntegrationTests", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BackendAgentHttpIntegrationTest {
    private static final String INSTALLATION_TOKEN = "e2e-installation-token-0123456789-abcdefghijklmnopqrstuvwxyz";
    private static final String AGENT_BACKEND_TOKEN = "e2e-agent-backend-token-0123456789-abcdefghijklmnopqrstuvwxyz";
    private static final String EXECUTION_AGENT_TOKEN = "e2e-execution-agent-token-0123456789-abcdefghijklmnopqrstuvwxyz";
    private static final String OPERATION_ID = "workspace.create_demo_file";
    private static final String DESTINATION = ".mvp-t02-demo.txt";
    private static final String CONTENT = "Development Automation Agent demo file.\n";
    private static final Path WORKSPACE = createWorkspace();
    private static final int AGENT_PORT = availablePort();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:postgresql://127.0.0.1:5433/development_automation_it");
        registry.add("spring.datasource.username", () -> "integration");
        registry.add("spring.datasource.password", () -> "");
        registry.add("app.installation-token", () -> INSTALLATION_TOKEN);
        registry.add("app.agent-backend-token", () -> AGENT_BACKEND_TOKEN);
        registry.add("app.execution-agent.url", () -> "http://127.0.0.1:" + AGENT_PORT);
        registry.add("app.execution-agent.token", () -> EXECUTION_AGENT_TOKEN);
        registry.add("app.workspace-id", () -> "e2e-workspace");
        registry.add("app.workspace-root", WORKSPACE::toString);
        registry.add("debug", () -> false);
        registry.add("logging.level.root", () -> "ERROR");
    }

    @LocalServerPort
    private int backendPort;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper mapper;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private Process agentProcess;
    private UUID approvalId;

    @BeforeEach
    void startExecutionAgent() throws Exception {
        Path agentDirectory = Path.of(System.getProperty("user.dir")).getParent().resolve("execution-agent");
        ProcessBuilder builder = new ProcessBuilder("node", "src/main.ts")
                .directory(agentDirectory.toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD);
        builder.environment().put("AGENT_PORT", Integer.toString(AGENT_PORT));
        builder.environment().put("BACKEND_URL", "http://127.0.0.1:" + backendPort);
        builder.environment().put("AGENT_BACKEND_TOKEN", AGENT_BACKEND_TOKEN);
        builder.environment().put("EXECUTION_AGENT_TOKEN", EXECUTION_AGENT_TOKEN);
        builder.environment().put("WORKSPACE_ID", "e2e-workspace");
        builder.environment().put("WORKSPACE_ROOT", WORKSPACE.toString());
        agentProcess = builder.start();
        awaitAgent();
    }

    @AfterEach
    void stopExecutionAgentAndRemoveDatabaseRows() throws Exception {
        if (agentProcess != null) {
            agentProcess.destroy();
            if (!agentProcess.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) {
                agentProcess.destroyForcibly();
                agentProcess.waitFor(3, java.util.concurrent.TimeUnit.SECONDS);
            }
        }
        if (approvalId != null) {
            jdbc.update("DELETE FROM execution_permits WHERE run_id IN "
                    + "(SELECT id FROM execution_runs WHERE approval_id=?)", approvalId);
            jdbc.update("DELETE FROM execution_runs WHERE approval_id=?", approvalId);
            jdbc.update("DELETE FROM audit_events WHERE approval_id=?", approvalId);
            jdbc.update("DELETE FROM approvals WHERE id=?", approvalId);
        }
    }

    @AfterAll
    static void removeTemporaryWorkspace() throws IOException {
        try (var paths = Files.walk(WORKSPACE)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    @Test
    void realHttpFlowExecutesOnceAndPersistsPermitAndResult() throws Exception {
        assertEquals(401, postAgent("/internal/executions", "{}", "wrong-execution-token").statusCode());
        assertEquals(401, postBackend("/internal/agent/execution-permits", "{}", null).statusCode());

        String correlationId = "e2e-" + UUID.randomUUID();
        String operation = operationJson(correlationId);
        HttpResponse<String> submitted = postBackend("/api/operations", operation, INSTALLATION_TOKEN);
        assertEquals(201, submitted.statusCode(), submitted.body());
        JsonNode approval = mapper.readTree(submitted.body());
        approvalId = UUID.fromString(approval.path("id").asText());
        assertEquals("PENDING", approval.path("status").asText());

        HttpResponse<String> approved = postBackend("/api/operations/" + approvalId + "/approve",
                "{}", INSTALLATION_TOKEN);
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals("APPROVED", mapper.readTree(approved.body()).path("status").asText());

        HttpResponse<String> executed = postBackend("/api/operations/" + approvalId + "/execute",
                operation, INSTALLATION_TOKEN);
        assertEquals(200, executed.statusCode(), executed.body());
        JsonNode run = mapper.readTree(executed.body());
        UUID runId = UUID.fromString(run.path("id").asText());
        assertEquals(approvalId.toString(), run.path("approvalId").asText());
        assertEquals("SUCCEEDED", run.path("status").asText(),
                "Real HTTP execution must complete; persisted run was " + run);
        assertEquals(OPERATION_ID, run.path("operationId").asText());
        assertEquals(0, run.path("exitCode").asInt());
        assertTrue(Files.isRegularFile(WORKSPACE.resolve(DESTINATION)));
        assertEquals(CONTENT, Files.readString(WORKSPACE.resolve(DESTINATION)));

        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM execution_runs WHERE id=? AND approval_id=? "
                + "AND status='SUCCEEDED' AND started_at IS NOT NULL AND finished_at IS NOT NULL",
                Integer.class, runId, approvalId));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM execution_permits WHERE run_id=? "
                + "AND nonce_hash ~ '^[0-9a-f]{64}$' AND parameter_hash=? AND expires_at > issued_at",
                Integer.class, runId, approval.path("parameterHash").asText()));
        assertEquals(1, auditCount(approvalId, "authorization.validated", "PERMIT_ISSUED"));
        assertEquals(1, auditCount(approvalId, "execution.started", "RUNNING"));
        assertEquals(1, auditCount(approvalId, "execution.succeeded", "SUCCEEDED"));

        HttpResponse<String> replay = postBackend("/api/operations/" + approvalId + "/execute",
                operation, INSTALLATION_TOKEN);
        assertEquals(200, replay.statusCode(), replay.body());
        JsonNode replayedRun = mapper.readTree(replay.body());
        assertEquals(runId.toString(), replayedRun.path("id").asText());
        assertEquals("SUCCEEDED", replayedRun.path("status").asText());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM execution_runs WHERE approval_id=?",
                Integer.class, approvalId));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM execution_permits WHERE run_id=?",
                Integer.class, runId));
        assertEquals(1, auditCount(approvalId, "execution.rejected", "REPLAY"));
    }

    @Test
    void nonexistentApprovalCannotReachExecutionAgent() throws Exception {
        UUID missing = UUID.randomUUID();
        HttpResponse<String> response = postBackend("/api/operations/" + missing + "/execute",
                operationJson("missing-approval"), INSTALLATION_TOKEN);
        assertEquals(409, response.statusCode(), response.body());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM execution_runs WHERE approval_id=?",
                Integer.class, missing));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM audit_events "
                + "WHERE event_type='execution.rejected' AND outcome='NOT_FOUND' AND correlation_id=?",
                Integer.class, "missing-approval"));
    }

    private int auditCount(UUID approval, String type, String outcome) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE approval_id=? "
                + "AND event_type=? AND outcome=?", Integer.class, approval, type, outcome);
    }

    private HttpResponse<String> postBackend(String path, String body, String token) throws Exception {
        return post("http://127.0.0.1:" + backendPort + path, body, token);
    }

    private HttpResponse<String> postAgent(String path, String body, String token) throws Exception {
        return post("http://127.0.0.1:" + AGENT_PORT + path, body, token);
    }

    private HttpResponse<String> post(String url, String body, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json");
        if (token != null) request.header("Authorization", "Bearer " + token);
        return http.send(request.POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static String operationJson(String correlationId) throws Exception {
        return new ObjectMapper().writeValueAsString(Map.of(
                "operationId", OPERATION_ID,
                "version", "1",
                "workspaceId", "e2e-workspace",
                "correlationId", correlationId,
                "arguments", Map.of()));
    }

    private void awaitAgent() throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (System.nanoTime() < deadline) {
            if (!agentProcess.isAlive()) throw new IllegalStateException("Execution Agent exited during startup");
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), AGENT_PORT), 100);
                return;
            } catch (IOException notReady) {
                Thread.sleep(100);
            }
        }
        throw new IllegalStateException("Execution Agent did not listen on loopback within 10 seconds");
    }

    private static Path createWorkspace() {
        try {
            return Files.createTempDirectory("daa-backend-agent-e2e-").toRealPath();
        } catch (IOException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    private static int availablePort() {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            return socket.getLocalPort();
        } catch (IOException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }
}
