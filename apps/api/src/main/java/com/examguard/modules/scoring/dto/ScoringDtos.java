package com.examguard.modules.scoring.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ScoringDtos {
    private ScoringDtos() {}

    public record PublishResultsRequest(
            @Size(max = 500) String reason
    ) {}

    public record RecalculateRequest(
            @NotNull UUID sourceQuestionId,
            @NotBlank String adjustmentType, // EXCLUDE_QUESTION | AWARD_ALL | MULTI_CORRECT
            List<@NotNull UUID> acceptedSourceOptionIds, // used when MULTI_CORRECT
            @NotBlank @Size(min = 5, max = 500) String reason
    ) {}

    public record ResultSummaryItem(
            UUID resultId,
            UUID attemptId,
            UUID studentId,
            String username,
            String fullName,
            String studentCode,
            String attemptStatus,
            String submissionType,
            Instant submittedAt,
            BigDecimal rawScore,
            BigDecimal finalScore,
            BigDecimal maxScore,
            boolean passed,
            boolean published,
            Instant publishedAt,
            int currentRevisionNo
    ) {}

    public record ResultRevisionView(
            UUID id,
            int revisionNo,
            BigDecimal previousScore,
            BigDecimal newScore,
            String adjustmentType,
            String reason,
            UUID changedBy,
            Instant createdAt
    ) {}

    public record SessionResultsResponse(
            UUID sessionId,
            String sessionCode,
            String sessionTitle,
            int totalResults,
            int publishedCount,
            BigDecimal averageScore,
            List<SessionQuestionRef> questions,
            List<ResultSummaryItem> results
    ) {}

    public record SessionQuestionRef(
            UUID sourceQuestionId,
            int displayOrder,
            String contentSnapshot,
            BigDecimal points,
            List<SessionOptionRef> options
    ) {}

    public record SessionOptionRef(
            UUID sourceOptionId,
            String labelSnapshot,
            boolean correct
    ) {}

    public record RecalculateResponse(
            UUID sessionId,
            int affectedResults,
            String adjustmentType
    ) {}

    public record StudentReceiptDetail(
            UUID examVersionQuestionId,
            int displayOrder,
            String content,
            List<UUID> selectedOptionIds,
            boolean correct,
            BigDecimal earnedPoints,
            BigDecimal maxPoints,
            String gradingNote
    ) {}

    public record StudentAttemptReceipt(
            UUID attemptId,
            UUID sessionId,
            String sessionTitle,
            String status,
            String submissionType,
            Instant startedAt,
            Instant submittedAt,
            int answeredCount,
            int totalQuestions,
            boolean scorePublished,
            BigDecimal finalScore,
            BigDecimal maxScore,
            Boolean passed,
            Instant publishedAt,
            List<StudentReceiptDetail> details
    ) {}
}

