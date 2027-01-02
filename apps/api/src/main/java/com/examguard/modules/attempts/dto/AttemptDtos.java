package com.examguard.modules.attempts.dto;

import com.examguard.modules.questions.dto.QuestionDtos.AttachmentView;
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

public final class AttemptDtos {
    private AttemptDtos() {}

    public record EnterSessionRequest(
            @Size(max = 160) String deviceFingerprint,
            @Size(max = 64) String browserFamily,
            @Size(max = 64) String browserVersion
    ) {}

    public record AttemptStateResponse(
            UUID attemptId,
            UUID sessionId,
            String sessionCode,
            String sessionTitle,
            int attemptNo,
            String status,
            boolean requireFaceVerification,
            boolean allowBackNavigation,
            boolean allowReviewBeforeSubmit,
            boolean enableBrowserMonitoring,
            boolean requireFullscreen,
            boolean enableContinuousAi,
            int aiCheckIntervalSeconds,
            Instant serverNow,
            Instant startedAt,
            Instant deadlineAt,
            long remainingSeconds,
            boolean duplicateDeviceDetected,
            Instant sessionStartsAt,
            Instant reverifyRequestedAt,
            String reverifyReason
    ) {}

    // Physically omits isCorrect and explanationSnapshot (Security invariant #9)
    public record WorkspaceOption(
            UUID optionId,
            String label,
            int displayOrder
    ) {}

    public record WorkspaceQuestion(
            UUID examVersionQuestionId,
            int displayOrder,
            String content,
            String questionType,
            BigDecimal points,
            boolean markedForReview,
            List<WorkspaceOption> options,
            List<AttachmentView> attachments
    ) {}

    public record SavedAnswerView(
            UUID examVersionQuestionId,
            List<UUID> selectedOptionIds,
            long answerVersion,
            Instant savedAt
    ) {}

    public record AttemptWorkspaceResponse(
            AttemptStateResponse attempt,
            List<WorkspaceQuestion> questions,
            Map<UUID, SavedAnswerView> savedAnswers
    ) {}

    public record SaveAnswerRequest(
            @NotNull UUID examVersionQuestionId,
            @NotNull List<UUID> selectedOptionIds,
            @NotBlank @Size(max = 128) String idempotencyKey,
            Long clientSequence,
            Long expectedAnswerVersion
    ) {}

    public record SaveAnswerResponse(
            UUID examVersionQuestionId,
            List<UUID> selectedOptionIds,
            long answerVersion,
            Instant savedAt,
            boolean deduplicated,
            Instant serverNow
    ) {}

    public record SyncAnswersRequest(
            @NotEmpty @Valid List<SaveAnswerRequest> operations
    ) {}

    public record SyncOperationOutcome(
            String idempotencyKey,
            UUID examVersionQuestionId,
            String outcome, // SAVED | DEDUPLICATED | CONFLICT
            long answerVersion,
            Instant savedAt
    ) {}

    public record SyncAnswersResponse(
            Instant serverNow,
            long remainingSeconds,
            String attemptStatus,
            List<SyncOperationOutcome> results
    ) {}

    public record MarkReviewRequest(
            boolean markedForReview
    ) {}

    public record HeartbeatResponse(
            UUID attemptId,
            String status,
            Instant serverNow,
            Instant deadlineAt,
            long remainingSeconds,
            Instant reverifyRequestedAt,
            String reverifyReason
    ) {}

    public record SubmitAttemptRequest(
            @Size(max = 128) String idempotencyKey
    ) {}
}

