package com.examguard.modules.exams.dto;

import com.examguard.modules.questions.dto.QuestionDtos.AttachmentView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ExamDtos {
    private ExamDtos() {}

    // --- Exam Policies ---
    public record PolicyRequest(
            @NotBlank @Size(max = 160) String name,
            boolean allowBackNavigation,
            boolean allowReviewBeforeSubmit,
            boolean requireFaceVerification,
            boolean requireLiveness,
            boolean enableContinuousAi,
            @Min(10) @Max(300) int aiCheckIntervalSeconds,
            boolean enableBrowserMonitoring,
            boolean requireFullscreen,
            boolean allowReconnectResume,
            @Min(30) @Max(1800) int maxReconnectGraceSeconds,
            boolean autoSubmitOnTimeout,
            @NotBlank String resultReleaseMode,
            boolean captureEvidenceOnAlert
    ) {}

    public record PolicyResponse(
            UUID id,
            String name,
            boolean allowBackNavigation,
            boolean allowReviewBeforeSubmit,
            boolean requireFaceVerification,
            boolean requireLiveness,
            boolean enableContinuousAi,
            int aiCheckIntervalSeconds,
            boolean enableBrowserMonitoring,
            boolean requireFullscreen,
            boolean allowReconnectResume,
            int maxReconnectGraceSeconds,
            boolean autoSubmitOnTimeout,
            String resultReleaseMode,
            boolean captureEvidenceOnAlert,
            Instant createdAt
    ) {}

    // --- Exam Templates / Blueprints ---
    public record BlueprintRule(
            UUID categoryId,
            String difficulty,
            @Min(1) @Max(200) int count,
            @DecimalMin("0.1") BigDecimal pointsEach
    ) {}

    public record TemplateRequest(
            @NotNull UUID subjectId,
            @NotBlank @Size(max = 160) String name,
            @NotEmpty @Valid List<BlueprintRule> rules,
            @Min(5) @Max(360) int defaultDurationMinutes
    ) {}

    public record TemplateResponse(
            UUID id,
            UUID subjectId,
            String name,
            List<BlueprintRule> rules,
            int defaultDurationMinutes,
            String status,
            Instant createdAt
    ) {}

    // --- Exam CRUD & Versioning ---
    public record ExamQuestionInput(
            @NotNull UUID questionId,
            @DecimalMin("0.1") BigDecimal points
    ) {}

    public record CreateExamRequest(
            @NotNull UUID subjectId,
            @NotBlank @Size(max = 48) String code,
            @NotBlank @Size(max = 200) String title,
            String description,
            @Min(5) @Max(360) int durationMinutes,
            @DecimalMin("0.0") BigDecimal passingScore,
            boolean shuffleQuestions,
            boolean shuffleOptions,
            @Min(1) @Max(20) int variantCount,
            UUID policyId,
            UUID templateId,
            @Valid List<ExamQuestionInput> questionItems,
            @Valid List<BlueprintRule> blueprintRules
    ) {}

    public record UpdateExamRequest(
            @NotBlank @Size(max = 200) String title,
            String description,
            @Min(5) @Max(360) int durationMinutes,
            @DecimalMin("0.0") BigDecimal passingScore,
            boolean shuffleQuestions,
            boolean shuffleOptions,
            @Min(1) @Max(20) int variantCount,
            UUID policyId,
            @Valid List<ExamQuestionInput> questionItems,
            @Valid List<BlueprintRule> blueprintRules
    ) {}

    public record PublishExamRequest(
            @Size(max = 500) String reason
    ) {}

    public record CreateNewVersionRequest(
            boolean refreshFromQuestionBank,
            @Size(max = 500) String reason
    ) {}

    public record CloneExamRequest(
            @Size(max = 48) String newCode,
            @Size(max = 200) String newTitle
    ) {}

    public record ArchiveExamRequest(
            @NotBlank @Size(max = 500) String reason
    ) {}

    // --- Teacher / Admin Full Views ---
    public record ExamSummaryResponse(
            UUID id,
            UUID subjectId,
            String code,
            String title,
            String description,
            int currentVersionNo,
            String currentVersionStatus,
            UUID publishedVersionId,
            String status,
            int durationMinutes,
            BigDecimal totalPoints,
            BigDecimal passingScore,
            int variantCount,
            int questionCount,
            UUID policyId,
            UUID ownerId,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record ExamOptionView(
            UUID id,
            UUID sourceOptionId,
            String labelSnapshot,
            boolean correct,
            int displayOrder
    ) {}

    public record ExamQuestionView(
            UUID id,
            UUID sourceQuestionId,
            UUID sourceQuestionVersionId,
            String contentSnapshot,
            String explanationSnapshot,
            String questionType,
            BigDecimal points,
            int displayOrder,
            String variantCode,
            List<ExamOptionView> options,
            List<AttachmentView> attachments
    ) {}

    public record ExamVersionSummary(
            UUID id,
            int versionNo,
            String titleSnapshot,
            int durationMinutes,
            BigDecimal totalPoints,
            BigDecimal passingScore,
            boolean shuffleQuestions,
            boolean shuffleOptions,
            int variantCount,
            UUID policyId,
            String status,
            Instant publishedAt,
            Instant createdAt
    ) {}

    public record ExamDetailResponse(
            UUID id,
            UUID subjectId,
            String code,
            String title,
            String description,
            int currentVersionNo,
            String status,
            UUID ownerId,
            ExamVersionSummary activeVersion,
            PolicyResponse policy,
            List<String> variants,
            List<ExamQuestionView> questions,
            List<ExamVersionSummary> versions,
            Instant createdAt,
            Instant updatedAt
    ) {}

    // --- Version Compare ---
    public record MetadataDiff(
            String field,
            String fromValue,
            String toValue
    ) {}

    public record QuestionDiffItem(
            UUID sourceQuestionId,
            String changeType, // ADDED, REMOVED, MODIFIED, UNCHANGED
            String fromContent,
            String toContent,
            BigDecimal fromPoints,
            BigDecimal toPoints,
            String summary
    ) {}

    public record VersionCompareResponse(
            UUID examId,
            int fromVersionNo,
            int toVersionNo,
            List<MetadataDiff> metadataDiffs,
            List<QuestionDiffItem> questionDiffs
    ) {}

    // --- Student-Safe Preview (Physically omits isCorrect and explanationSnapshot) ---
    public record StudentOptionPreview(
            UUID optionId,
            String label,
            int displayOrder
    ) {}

    public record StudentQuestionPreview(
            UUID questionItemId,
            String content,
            String questionType,
            BigDecimal points,
            int displayOrder,
            List<StudentOptionPreview> options,
            List<AttachmentView> attachments
    ) {}

    public record StudentExamPreviewResponse(
            UUID examId,
            String code,
            String title,
            int versionNo,
            String variantCode,
            int durationMinutes,
            BigDecimal totalPoints,
            List<StudentQuestionPreview> questions
    ) {}
}

