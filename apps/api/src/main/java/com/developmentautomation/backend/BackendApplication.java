package com.developmentautomation.backend;

import com.developmentautomation.backend.authorization.ApprovalManager;
import com.developmentautomation.backend.authorization.AuthorizationService;
import com.developmentautomation.backend.authorization.OperationCatalog;
import com.developmentautomation.backend.authorization.PolicyEngine;
import com.developmentautomation.backend.authorization.AuthorizationPersistence;
import com.developmentautomation.backend.workspace.Workspace;
import com.developmentautomation.backend.workspace.WorkspaceRegistry;
import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.boot.web.server.ConfigurableWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;

@SpringBootApplication
public class BackendApplication {
    public static void main(String[] args) {
        SpringApplication.run(BackendApplication.class, args);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    WebServerFactoryCustomizer<ConfigurableWebServerFactory> loopbackOnly(Environment environment) {
        return factory -> {
            if (!"127.0.0.1".equals(environment.getProperty("server.address"))) {
                throw new IllegalStateException("Backend must bind only to IPv4 loopback");
            }
            try {
                factory.setAddress(InetAddress.getByName("127.0.0.1"));
            } catch (UnknownHostException impossible) {
                throw new IllegalStateException("IPv4 loopback is unavailable", impossible);
            }
        };
    }

    @Bean
    WorkspaceRegistry workspaceRegistry(@Value("${app.workspace-id}") String workspaceId,
            @Value("${app.workspace-root}") String workspaceRoot) {
        Path configured = Path.of(workspaceRoot).toAbsolutePath().normalize();
        if (!Files.isDirectory(configured, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(configured)) {
            throw new IllegalStateException("Configured workspace root must be an existing non-link directory");
        }
        Path root;
        try {
            root = configured.toRealPath();
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("Configured workspace root cannot be canonicalized", failure);
        }
        Workspace workspace = new Workspace(workspaceId, root, true);
        return id -> workspaceId.equals(id) ? Optional.of(workspace) : Optional.empty();
    }

    @Bean
    AuthorizationService authorizationService(AuthorizationPersistence persistence,
            WorkspaceRegistry registry, Clock clock) {
        return new AuthorizationService(new PolicyEngine(new OperationCatalog(registry)),
                new ApprovalManager(persistence, clock, Duration.ofMinutes(10)), persistence, clock);
    }

    @Bean
    ApplicationRunner executionRecovery(AuthorizationPersistence persistence, Clock clock) {
        return args -> persistence.markOrphanedExecutionsIndeterminate(clock.instant());
    }
}
