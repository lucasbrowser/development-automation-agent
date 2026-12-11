package com.developmentautomation.backend.http;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Map<String, String>> invalidRequest() {
        return ResponseEntity.badRequest().body(Map.of("error", "Invalid request"));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> invalidOperation() {
        return ResponseEntity.badRequest().body(Map.of("error", "Invalid operation request"));
    }

    @ExceptionHandler(IllegalStateException.class)
    ResponseEntity<Map<String, String>> invalidState() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", "Request state conflict"));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> status(ResponseStatusException exception) {
        HttpStatus status = HttpStatus.valueOf(exception.getStatusCode().value());
        return ResponseEntity.status(status).body(Map.of("error", status.is4xxClientError()
                ? "Request could not be completed" : "Internal error"));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, String>> internal() {
        return ResponseEntity.internalServerError().body(Map.of("error", "Internal error"));
    }
}
