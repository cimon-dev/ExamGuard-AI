package com.examguard.modules.proctoring.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ProctoringDtos {
    private ProctoringDtos() {}

    public record BrowserEventItem(
            @NotBlank @Size(max = 64) String eventType,
            Instant clientTimestamp,
            Integer durationMs,
            Long sequenceNo,
            Map<String, Object> metadata
    ) {}

    public record BrowserEventsBatchRequest(
            @NotEmpty @Size(max = 50) @Valid List<BrowserEventItem> events
    ) {}

    public record BrowserEventsBatchResponse(
            UUID attemptId,
            int acceptedCount,
            int deduplicatedCount,
            int alertsTriggered,
            BigDecimal currentRiskScore,
            Instant serverNow
    ) {}

    public record AiFrameRequest(
            @NotBlank String imageBase64,
            @Size(max = 48) String triggerReason
    ) {}

    public record AiFrameResponse(
            UUID attemptId,
            String status, // OK | NO_FACE | MULTIPLE_FACES | OBSTRUCTED | UNREADABLE_FRAME | SERVICE_UNAVAILABLE
            int faceCount,
            Boolean identityMatched,
            boolean confirmationRequired,
            boolean alertCreated,
            BigDecimal currentRiskScore,
            int latencyMs,
            Instant serverNow
    ) {}

    public record ReviewAlertRequest(
            @NotBlank String decision, // FALSE_POSITIVE | NORMAL | NEEDS_FOLLOWUP | ESCALATE_INCIDENT
            @NotBlank @Size(min = 3, max = 500) String note
    ) {}

    public record EvidenceAccessUrlResponse(
            UUID evidenceId,
            String url,
            Instant expiresAt,
            String mimeType
    ) {}

    public record ProctorSessionItem(
            UUID sessionId,
            String code,
            String title,
            String examTitle,
            String status,
            Instant startsAt,
            Instant endsAt,
            long studentCount,
            long activeAttemptCount,
            long openAlertCount
    ) {}

    public record MonitoredStudentItem(
            UUID studentId,
            String username,
            String fullName,
            String studentCode,
            String assignedVariantCode,
            UUID attemptId,
            String attemptStatus,
            Instant startedAt,
            Instant deadlineAt,
            Instant lastHeartbeatAt,
            BigDecimal riskScore,
            int openAlertCount,
            String latestSignalType,
            Instant latestSignalAt
    ) {}

    public record AlertView(
            UUID id,
            UUID attemptId,
            String alertType,
            String severity,
            int signalCount,
            BigDecimal riskContribution,
            Map<String, Object> explanation,
            String status,
            Instant firstSeenAt,
            Instant lastSeenAt,
            UUID evidenceAssetId
    ) {}

    public record EventView(
            UUID id,
            String source,
            String eventType,
            String severity,
            Instant clientTimestamp,
            Instant serverTimestamp,
            Integer durationMs,
            Long sequenceNo,
            Map<String, Object> metadata,
            UUID evidenceAssetId
    ) {}

    public record ReviewView(
            UUID id,
            UUID alertId,
            UUID reviewerId,
            String reviewerName,
            String decision,
            String note,
            Instant createdAt
    ) {}

    public record SessionMonitorResponse(
            UUID sessionId,
            String sessionCode,
            String sessionTitle,
            String sessionStatus,
            int inProgressCount,
            int submittedCount,
            int requiresReviewCount,
            int openAlertCount,
            List<MonitoredStudentItem> students,
            List<AlertView> recentAlerts
    ) {}

    public record AttemptProctoringTimelineResponse(
            UUID attemptId,
            UUID sessionId,
            UUID studentId,
            String studentName,
            String studentCode,
            String attemptStatus,
            BigDecimal riskScore,
            List<AlertView> alerts,
            List<EventView> events,
            List<ReviewView> reviews
    ) {}

    public record RealtimeAlertMessage(
            String type, // ALERT_UPSERT | ALERT_REVIEWED
            UUID sessionId,
            UUID attemptId,
            UUID studentId,
            String studentName,
            BigDecimal riskScore,
            AlertView alert,
            Instant timestamp
    ) {}

    public record RealtimeStudentStatusMessage(
            UUID sessionId,
            UUID attemptId,
            UUID studentId,
            String attemptStatus,
            BigDecimal riskScore,
            int openAlertCount,
            String latestSignalType,
            Instant timestamp
    ) {}
}
