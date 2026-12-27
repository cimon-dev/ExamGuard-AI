package com.examguard.modules.face.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "liveness_logs")
public class LivenessLogEntity {

    @Id
    private UUID id;

    @Column(name = "verification_log_id")
    private UUID verificationLogId;

    @Column(name = "attempt_id")
    private UUID attemptId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "challenge_nonce", nullable = false, unique = true, length = 128)
    private String challengeNonce;

    @Column(name = "challenge_type", nullable = false, length = 24)
    private String challengeType;

    @Column(name = "challenge_expires_at", nullable = false)
    private Instant challengeExpiresAt;

    @Column(name = "used_at")
    private Instant usedAt;

    @Column(name = "passed")
    private Boolean passed;

    @Column(name = "liveness_score", precision = 6, scale = 4)
    private BigDecimal livenessScore;

    @Column(name = "frame_count")
    private Integer frameCount;

    @Column(name = "latency_ms")
    private Integer latencyMs;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getVerificationLogId() { return verificationLogId; }
    public void setVerificationLogId(UUID verificationLogId) { this.verificationLogId = verificationLogId; }
    public UUID getAttemptId() { return attemptId; }
    public void setAttemptId(UUID attemptId) { this.attemptId = attemptId; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public String getChallengeNonce() { return challengeNonce; }
    public void setChallengeNonce(String challengeNonce) { this.challengeNonce = challengeNonce; }
    public String getChallengeType() { return challengeType; }
    public void setChallengeType(String challengeType) { this.challengeType = challengeType; }
    public Instant getChallengeExpiresAt() { return challengeExpiresAt; }
    public void setChallengeExpiresAt(Instant challengeExpiresAt) { this.challengeExpiresAt = challengeExpiresAt; }
    public Instant getUsedAt() { return usedAt; }
    public void setUsedAt(Instant usedAt) { this.usedAt = usedAt; }
    public Boolean getPassed() { return passed; }
    public void setPassed(Boolean passed) { this.passed = passed; }
    public BigDecimal getLivenessScore() { return livenessScore; }
    public void setLivenessScore(BigDecimal livenessScore) { this.livenessScore = livenessScore; }
    public Integer getFrameCount() { return frameCount; }
    public void setFrameCount(Integer frameCount) { this.frameCount = frameCount; }
    public Integer getLatencyMs() { return latencyMs; }
    public void setLatencyMs(Integer latencyMs) { this.latencyMs = latencyMs; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
