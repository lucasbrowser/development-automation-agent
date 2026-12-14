package com.developmentautomation.backend.execution;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public final class HttpAgentExecutionClient implements AgentExecutionClient {
    private final String endpoint;
    private final String token;
    private final ObjectMapper mapper;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    public HttpAgentExecutionClient(@Value("${app.execution-agent.url}") String endpoint,
            @Value("${app.execution-agent.token}") String token, ObjectMapper mapper) {
        this.endpoint = endpoint;
        this.token = token;
        this.mapper = mapper;
    }

    @Override
    public void dispatch(AgentDispatch dispatch) {
        if (token == null || token.length() < 43) {
            throw new IllegalStateException("Execution Agent is not configured");
        }
        URI uri = URI.create(endpoint);
        if (!"http".equals(uri.getScheme()) || !"127.0.0.1".equals(uri.getHost())) {
            throw new IllegalStateException("Execution Agent endpoint must use IPv4 loopback");
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(uri.resolve("/internal/executions"))
                    .timeout(Duration.ofSeconds(12))
                    .header("Authorization", "Bearer " + token)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(mapper.writeValueAsBytes(dispatch)))
                    .build();
            HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Execution Agent rejected dispatch");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Execution Agent dispatch was interrupted", interrupted);
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("Execution Agent dispatch outcome is unknown", failure);
        }
    }
}
