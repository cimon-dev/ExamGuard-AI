package com.examguard.modules.questions.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class QuestionDtos {

    private QuestionDtos() {}

    public record CategoryRequest(
            @NotNull UUID subjectId,
            UUID parentId,
            @NotBlank @Size(max = 48) String code,
            @NotBlank @Size(max = 160) String name
    ) {}

    public record CategoryResponse(UUID id, UUID subjectId, UUID parentId, String code, String name, String status) {}

    public record OptionInput(
            UUID optionId, // optional when updating existing option
            @NotBlank String labelText,
            boolean correct
    ) {}

    public record CreateQuestionRequest(
            @NotNull UUID subjectId,
            UUID categoryId,
            @NotBlank String questionType, // SINGLE_CHOICE | MULTIPLE_CHOICE | TRUE_FALSE
            @NotBlank String difficulty,   // EASY | MEDIUM | HARD
            @NotNull @DecimalMin("0.10") BigDecimal points,
            @NotBlank String contentText,
            String explanationText,
            @NotEmpty @Size(min = 2, max = 10) @Valid List<OptionInput> options,
            List<String> tags
    ) {}

    public record UpdateQuestionRequest(
            UUID categoryId,
            @NotBlank String questionType,
            @NotBlank String difficulty,
            @NotNull @DecimalMin("0.10") BigDecimal points,
            @NotBlank String contentText,
            String explanationText,
            @NotEmpty @Size(min = 2, max = 10) @Valid List<OptionInput> options,
            List<String> tags
    ) {}

    public record ArchiveQuestionRequest(@NotBlank @Size(min = 5, max = 500) String reason) {}

    public record OptionView(UUID optionId, String labelText, boolean correct, int sortOrder) {}

    public record AttachmentView(UUID id, String fileName, String mimeType, long sizeBytes, Instant createdAt) {}

    public record QuestionResponse(
            UUID id,
            UUID subjectId,
            UUID categoryId,
            String questionType,
            String difficulty,
            int currentVersionNo,
            UUID currentVersionId,
            BigDecimal points,
            String status,
            UUID ownerId,
            String contentText,
            String explanationText,
            List<OptionView> options,
            List<String> tags,
            List<AttachmentView> attachments,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record QuestionVersionView(
            UUID versionId,
            int versionNo,
            String contentText,
            String explanationText,
            BigDecimal points,
            List<OptionView> options,
            List<AttachmentView> attachments,
            UUID createdBy,
            Instant createdAt
    ) {}

    public record ImportErrorItem(int rowNumber, String field, String code) {}

    public record QuestionImportResult(
            int totalRows,
            int importedCount,
            int skippedCount,
            List<ImportErrorItem> errors
    ) {}
}

