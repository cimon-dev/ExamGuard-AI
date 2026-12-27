package com.examguard.modules.system.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class SystemDtos {
    private SystemDtos() {}

    public record SystemSettingView(
            String key,
            Object value,
            String category,
            String description,
            UUID updatedBy,
            Instant updatedAt
    ) {}

    public record UpdateSettingRequest(
            @NotNull Object value,
            @NotBlank @Size(min = 5, max = 500) String reason
    ) {}

    public record ServiceComponentHealth(
            String name,
            String status, // UP | DOWN | DEGRADED
            long latencyMs,
            String detail
    ) {}

    public record BackgroundJobLogView(
            UUID id,
            String jobName,
            Instant startedAt,
            Instant finishedAt,
            String status,
            int processedCount,
            Map<String, Object> summary,
            String errorCode
    ) {}

    public record SystemHealthOverview(
            String overallStatus,
            Instant checkedAt,
            List<ServiceComponentHealth> services,
            List<BackgroundJobLogView> recentJobs
    ) {}

    public record RetentionRunResult(
            int evidencePurged,
            int faceProfilesPurged,
            Instant completedAt
    ) {}
}

