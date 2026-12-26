package com.examguard.modules.health;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1/health")
public class HealthController {

    private final AiServiceClient aiServiceClient;

    public HealthController(AiServiceClient aiServiceClient) {
        this.aiServiceClient = aiServiceClient;
    }

    @GetMapping
    public ResponseEntity<HealthResponse> health() {
        return ResponseEntity.ok(new HealthResponse(
                "UP",
                "examguard-api",
                Instant.now()
        ));
    }

    @GetMapping("/ai")
    public ResponseEntity<AiServiceClient.AiHealthStatus> aiHealth() {
        return ResponseEntity.ok(aiServiceClient.checkReadiness());
    }

    public record HealthResponse(String status, String service, Instant timestamp) {}
}

