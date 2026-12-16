package com.tvmonitoring.backend.controller;

import com.tvmonitoring.backend.dto.HealthResponse;
import com.tvmonitoring.backend.service.DatabaseHealthService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {
    private final DatabaseHealthService databaseHealth;

    public HealthController(DatabaseHealthService databaseHealth) {
        this.databaseHealth = databaseHealth;
    }

    @GetMapping(value = "/api/v1/health", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<HealthResponse> health() {
        boolean available = databaseHealth.isAvailable();
        return ResponseEntity.status(available ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE)
                .cacheControl(CacheControl.noStore())
                .body(new HealthResponse(available ? "UP" : "DOWN"));
    }
}
