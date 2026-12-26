package com.examguard.modules.health;

import com.examguard.common.web.TraceIdFilter;
import com.examguard.config.AiServiceProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Component
public class AiServiceClient {

    private static final Logger log = LoggerFactory.getLogger(AiServiceClient.class);

    private final RestClient restClient;
    private final AiServiceProperties properties;

    public AiServiceClient(
            @Qualifier("aiRestClient") RestClient restClient,
            AiServiceProperties properties
    ) {
        this.restClient = restClient;
        this.properties = properties;
    }

    public AiHealthStatus checkReadiness() {
        String traceId = MDC.get(TraceIdFilter.MDC_KEY);
        if (traceId == null) {
            traceId = "health-check";
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> body = restClient.get()
                    .uri("/internal/v1/status")
                    .header("X-Service-Key", properties.internalSecret())
                    .header("X-Correlation-Id", traceId)
                    .retrieve()
                    .body(Map.class);

            if (body == null) {
                return new AiHealthStatus("DEGRADED", false, "unknown");
            }
            boolean ready = Boolean.TRUE.equals(body.get("ready"));
            String model = String.valueOf(body.getOrDefault("modelName", "unknown"));
            return new AiHealthStatus(ready ? "UP" : "LOADING", ready, model);
        } catch (Exception ex) {
            log.warn("AI service readiness check failed [traceId={}]: {}", traceId, ex.getMessage());
            return new AiHealthStatus("UNAVAILABLE", false, "unknown");
        }
    }

    public record AiHealthStatus(String status, boolean ready, String modelName) {}
}
