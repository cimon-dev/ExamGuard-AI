package com.examguard.modules.control.dto;

import com.examguard.modules.incidents.dto.IncidentDtos.IncidentSummaryView;
import com.examguard.modules.incidents.dto.IncidentDtos.RecoveryActionView;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ControlDtos {
    private ControlDtos() {}

    public record ExtendTimeRequest(
            @Min(1) @Max(180) int minutes,
            @NotBlank @Size(min = 5, max = 500) String reason,
            UUID incidentId
    ) {}

    public record ExtendSessionTimeRequest(
            @Min(1) @Max(180) int minutes,
            @NotBlank String scope, // SESSION | GROUP
            List<UUID> attemptIds,
            @NotBlank @Size(min = 5, max = 500) String reason
    ) {}

    public record ReasonRequest(
            @NotBlank @Size(min = 5, max = 500) String reason,
            UUID incidentId
    ) {}

    public record ResetAttemptRequest(
            boolean voidOldAttempt,
            @NotBlank @Size(min = 5, max = 500) String reason,
            UUID incidentId
    ) {}

    public record ReopenAttemptRequest(
            @Min(1) @Max(180) int extraMinutes,
            @NotBlank @Size(min = 5, max = 500) String reason,
            UUID incidentId
    ) {}

    public record ReissueExamRequest(
            @NotNull UUID targetExamVersionId,
            @NotBlank @Size(min = 5, max = 500) String reason,
            UUID incidentId
    ) {}

    public record RestoreSnapshotRequest(
            @NotNull UUID snapshotId,
            @NotBlank @Size(min = 5, max = 500) String reason,
            UUID incidentId
    ) {}

    public record SendMessageRequest(
            @NotBlank @Size(min = 3, max = 500) String message,
            @NotBlank @Size(min = 5, max = 500) String reason
    ) {}

    public record StudentAccessRequest(
            @NotBlank String action, // LOCK | UNLOCK
            @NotBlank @Size(min = 5, max = 500) String reason
    ) {}

    public record ControlCounters(
            int totalStudents,
            int notStarted,
            int authenticating,
            int ready,
            int inProgress,
            int interrupted,
            int reconnecting,
            int paused,
            int requiresReview,
            int submitted,
            int autoSubmitted,
            int openAlerts,
            int openIncidents
    ) {}

    public record ControlStudentRow(
            UUID studentId,
            String username,
            String fullName,
            String studentCode,
            String accessStatus,
            String assignedVariantCode,
            UUID attemptId,
            Integer attemptNo,
            String attemptStatus,
            long remainingSeconds,
            String connectionState, // ONLINE | STALE | OFFLINE
            BigDecimal riskScore,
            int openAlertCount,
            int openIncidentCount,
            Instant lastHeartbeatAt,
            Instant deadlineAt,
            Instant reverifyRequestedAt // null = nothing pending
    ) {}

    public record SessionControlDashboardResponse(
            UUID sessionId,
            String sessionCode,
            String sessionTitle,
            String sessionStatus,
            UUID examVersionId,
            boolean canManage, // co-teacher or creator: may decide the outcome of attempts
            boolean canExtendTime,
            boolean canPauseResume,
            ControlCounters counters,
            List<ControlStudentRow> students,
            int page,
            int size,
            long totalItems,
            int totalPages
    ) {}

    public record AnswerInspectionItem(
            UUID examVersionQuestionId,
            int displayOrder,
            String content,
            List<String> selectedLabels,
            long answerVersion,
            Instant savedAt
    ) {}

    public record SnapshotView(
            UUID id,
            String snapshotType,
            int answerCount,
            Map<String, Object> timerSnapshot,
            Instant createdAt
    ) {}

    public record ExtensionView(
            UUID id,
            String scope,
            int addedMinutes,
            Instant oldDeadlineAt,
            Instant newDeadlineAt,
            String reason,
            String actorName,
            Instant createdAt
    ) {}

    public record InterventionView(
            UUID id,
            String actionType,
            String reason,
            Map<String, Object> beforeState,
            Map<String, Object> afterState,
            String actorName,
            UUID incidentId,
            Instant createdAt
    ) {}

    public record AttemptControlDetailResponse(
            UUID attemptId,
            UUID sessionId,
            UUID studentId,
            String studentName,
            String studentCode,
            int attemptNo,
            UUID previousAttemptId,
            String status,
            Instant startedAt,
            Instant deadlineAt,
            long remainingSeconds,
            int extendedSeconds,
            int accumulatedPauseSeconds,
            BigDecimal riskScore,
            Instant reverifyRequestedAt, // null = nothing pending
            List<AnswerInspectionItem> answers,
            List<SnapshotView> snapshots,
            List<ExtensionView> extensions,
            List<InterventionView> interventions,
            List<IncidentSummaryView> incidents,
            List<RecoveryActionView> recoveryActions
    ) {}

    public record StudentControlCommandMessage(
            String command, // TIMER_UPDATED | ATTEMPT_PAUSED | ATTEMPT_RESUMED | FORCE_SUBMITTED | ATTEMPT_RESET | ATTEMPT_VOIDED | ATTEMPT_RESHUFFLED | FORCE_REVERIFY | REVERIFY_CLOSED | ANSWERS_RESTORED | TEACHER_MESSAGE | ACCESS_LOCKED
            UUID attemptId,
            String status,
            Instant deadlineAt,
            Long remainingSeconds,
            String message,
            UUID newAttemptId,
            Instant serverNow
    ) {}

    public record BulkExtendResult(
            UUID sessionId,
            int affectedAttempts,
            int addedMinutes
    ) {}

    public record ResetAttemptResult(
            UUID oldAttemptId,
            String oldStatus,
            UUID newAttemptId,
            int newAttemptNo,
            String newStatus
    ) {}
}

