package com.developmentautomation.backend.http;

import com.developmentautomation.backend.authorization.AuthorizationPersistence;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/executions")
public class ExecutionController {
    private final AuthorizationPersistence persistence;

    public ExecutionController(AuthorizationPersistence persistence) {
        this.persistence = persistence;
    }

    @GetMapping("/{id}")
    public OperationController.ExecutionView get(@PathVariable("id") UUID id) {
        return OperationController.ExecutionView.from(persistence.findExecution(id).orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Execution not found")));
    }
}
