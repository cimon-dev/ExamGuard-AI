package com.examguard.modules.scoring.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/** A teacher's correction of one faulty question, valid for every submission of the session. */
@Entity
@Table(name = "session_grading_adjustments")
public class SessionGradingAdjustmentEntity {

    @Id
    private UUID id;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "source_question_id", nullable = false)
    private UUID sourceQuestionId;

    @Column(name = "adjustment_type", nullable = false, length = 32)
    private String adjustmentType;

    /** Only used by MULTI_CORRECT. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "accepted_source_option_ids", nullable = false, columnDefinition = "jsonb")
    private String acceptedSourceOptionIdsJson = "[]";

    @Column(name = "reason", nullable = false, length = 500)
    private String reason;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getSessionId() { return sessionId; }
    public void setSessionId(UUID sessionId) { this.sessionId = sessionId; }
    public UUID getSourceQuestionId() { return sourceQuestionId; }
    public void setSourceQuestionId(UUID sourceQuestionId) { this.sourceQuestionId = sourceQuestionId; }
    public String getAdjustmentType() { return adjustmentType; }
    public void setAdjustmentType(String adjustmentType) { this.adjustmentType = adjustmentType; }
    public String getAcceptedSourceOptionIdsJson() { return acceptedSourceOptionIdsJson; }
    public void setAcceptedSourceOptionIdsJson(String json) { this.acceptedSourceOptionIdsJson = json; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
