package com.examguard.modules.face.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "face_verification_logs")
public class FaceVerificationLogEntity {

    @Id
    private UUID id;

    @Column(name = "attempt_id")
    private UUID attemptId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "phase", nullable = false, length = 24)
    private String phase;

    @Column(name = "model_registry_id")
    private UUID modelRegistryId;

    @Column(name = "similarity_score", precision = 6, scale = 4)
    private BigDecimal similarityScore;

    @Column(name = "threshold_used", precision = 6, scale = 4)
    private BigDecimal thresholdUsed;

    @Column(name = "decision", nullable = false, length = 24)
    private String decision;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "quality_json", columnDefinition = "jsonb")
    private String qualityJson;

    @Column(name = "latency_ms")
    private Integer latencyMs;

    @Column(name = "trace_id", length = 64)
    private String traceId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getAttemptId() { return attemptId; }
    public void setAttemptId(UUID attemptId) { this.attemptId = attemptId; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public String getPhase() { return phase; }
    public void setPhase(String phase) { this.phase = phase; }
    public UUID getModelRegistryId() { return modelRegistryId; }
    public void setModelRegistryId(UUID modelRegistryId) { this.modelRegistryId = modelRegistryId; }
    public BigDecimal getSimilarityScore() { return similarityScore; }
    public void setSimilarityScore(BigDecimal similarityScore) { this.similarityScore = similarityScore; }
    public BigDecimal getThresholdUsed() { return thresholdUsed; }
    public void setThresholdUsed(BigDecimal thresholdUsed) { this.thresholdUsed = thresholdUsed; }
    public String getDecision() { return decision; }
    public void setDecision(String decision) { this.decision = decision; }
    public String getQualityJson() { return qualityJson; }
    public void setQualityJson(String qualityJson) { this.qualityJson = qualityJson; }
    public Integer getLatencyMs() { return latencyMs; }
    public void setLatencyMs(Integer latencyMs) { this.latencyMs = latencyMs; }
    public String getTraceId() { return traceId; }
    public void setTraceId(String traceId) { this.traceId = traceId; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
