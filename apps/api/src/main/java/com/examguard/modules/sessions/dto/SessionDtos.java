package com.examguard.modules.sessions.dto;

import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class SessionDtos {
    private SessionDtos() {}

    public record CreateSessionRequest(
            UUID classId,
            @NotNull UUID examVersionId,
            @NotBlank @Size(max = 48) String code,
            @NotBlank @Size(max = 200) String title,
            @NotNull Instant checkinOpenAt,
            @NotNull Instant startsAt,
            @NotNull Instant endsAt,
            @Min(5) @Max(360) Integer durationMinutes,
            @Min(0) @Max(600) Integer gracePeriodSeconds,
            @Min(1) @Max(10) Integer maxAttempts,
            UUID policyId,
            List<UUID> studentIds
    ) {}

    public record AssignStudentsRequest(
            UUID classId,
            List<UUID> studentIds
    ) {}

    public record AssignProctorRequest(
            @NotNull UUID userId,
            @NotBlank String roleType, // TEACHER | PROCTOR
            boolean canExtendTime,
            boolean canPauseResume
    ) {}

    public record TransitionSessionRequest(
            @NotBlank String targetStatus,
            @Size(max = 500) String reason
    ) {}

    public record UpdateSessionPolicyRequest(
            @NotNull Map<String, Object> policyPatch,
            @NotBlank @Size(min = 5, max = 500) String reason
    ) {}

    public record SessionStudentView(
            UUID studentId,
            String username,
            String fullName,
            String studentCode,
            String accessStatus,
            String assignedVariantCode,
            Instant assignedAt,
            UUID latestAttemptId,
            String latestAttemptStatus
    ) {}

    public record SessionProctorView(
            UUID userId,
            String username,
            String fullName,
            String roleType,
            boolean canExtendTime,
            boolean canPauseResume
    ) {}

    public record SessionPolicyVersionView(
            int versionNo,
            Map<String, Object> policySnapshot,
            String changeReason,
            UUID changedBy,
            Instant createdAt
    ) {}

    public record SessionSummaryResponse(
            UUID id,
            UUID classId,
            UUID examVersionId,
            String examTitle,
            int examVersionNo,
            String code,
            String title,
            Instant checkinOpenAt,
            Instant startsAt,
            Instant endsAt,
            int durationMinutes,
            int gracePeriodSeconds,
            int maxAttempts,
            String status,
            int activePolicyVersionNo,
            long studentCount,
            UUID createdBy,
            Instant createdAt
    ) {}

    public record SessionDetailResponse(
            SessionSummaryResponse summary,
            List<SessionStudentView> students,
            List<SessionProctorView> proctors,
            List<SessionPolicyVersionView> policyVersions
    ) {}

    public record StudentSessionItem(
            UUID sessionId,
            String code,
            String title,
            String examTitle,
            Instant checkinOpenAt,
            Instant startsAt,
            Instant endsAt,
            int durationMinutes,
            String sessionStatus,
            String accessStatus,
            String assignedVariantCode,
            boolean requireFaceVerification,
            boolean requireLiveness,
            UUID latestAttemptId,
            String latestAttemptStatus,
            Instant latestSubmittedAt,
            /** The newest attempt that was handed in, even when the student has begun another one since. */
            UUID latestSubmittedAttemptId,
            /** The student has an attempt to go on with, or may still begin one. */
            boolean attemptAvailable
    ) {}
}

