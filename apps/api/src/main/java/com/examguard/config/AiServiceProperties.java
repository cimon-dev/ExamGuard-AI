package com.examguard.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.ai")
public record AiServiceProperties(
        String baseUrl,
        String internalSecret,
        int connectTimeoutMs,
        int readTimeoutMs
) {}

