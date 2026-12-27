package com.examguard.modules.face.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class FaceDtos {
    private FaceDtos() {}

    public record FaceQualityView(
            double blur,
            double brightness,
            double faceSizeRatio,
            boolean passed,
            String reasonCode
    ) {}

    public record FaceProfileResponse(
            boolean enrolled,
            String status, // NOT_ENROLLED | ACTIVE | REVOKED | PURGED
            boolean consentAccepted,
            String consentVersion,
            Instant consentedAt,
            String modelName,
            String modelVersion,
            BigDecimal qualityScore,
            Instant retentionExpiresAt,
            long versionCount,
            Instant updatedAt
    ) {}

    public record EnrollFaceRequest(
            boolean consentAccepted,
            @Size(max = 32) String consentVersion,
            @NotBlank String imageBase64,
            @Size(max = 255) String updateReason
    ) {}

    public record PurgeFaceProfileRequest(
            @NotBlank @Size(min = 5, max = 500) String reason
    ) {}

    public record CreateChallengeRequest(
            @NotNull UUID attemptId
    ) {}

    public record FaceChallengeResponse(
            UUID challengeId,
            UUID attemptId,
            String nonce,
            String challengeType, // BLINK | TURN_LEFT | TURN_RIGHT
            String instruction,
            Instant expiresAt,
            int requiredFrames
    ) {}

    public record VerifyFaceRequest(
            @NotNull UUID challengeId,
            @NotBlank @Size(max = 128) String nonce,
            @NotNull UUID attemptId,
            @NotEmpty @Size(min = 3, max = 12) List<@NotBlank String> framesBase64
    ) {}

    public record VerifyFaceResponse(
            UUID verificationLogId,
            UUID attemptId,
            String attemptStatus,
            String decision, // VERIFIED | NOT_VERIFIED | RETRY_REQUIRED | MANUAL_REVIEW | SERVICE_UNAVAILABLE
            String reasonCode,
            Boolean livenessPassed,
            BigDecimal livenessScore,
            BigDecimal similarityScore,
            BigDecimal thresholdUsed,
            int remainingRetries,
            boolean fallbackToManualReview,
            int latencyMs,
            FaceQualityView quality
    ) {}

    public record ApproveCheckInRequest(
            @NotBlank @Size(min = 5, max = 500) String reason
    ) {}
}
