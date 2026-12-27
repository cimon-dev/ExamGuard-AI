package com.examguard.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.evidence")
public record EvidenceProperties(
        String signingSecret,
        long urlTtlSeconds
) {}
