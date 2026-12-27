package com.examguard.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.biometric")
public record BiometricProperties(
        String aesKeyV1,
        short activeKeyVersion,
        double similarityThreshold,
        int maxVerifyRetries,
        int challengeTtlSeconds,
        String consentVersion
) {}
