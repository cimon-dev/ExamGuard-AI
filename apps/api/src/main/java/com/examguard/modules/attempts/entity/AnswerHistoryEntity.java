package com.examguard.modules.attempts.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "answer_history")
public class AnswerHistoryEntity {

    @Id
    private UUID id;

    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;

    @Column(name = "exam_version_question_id", nullable = false)
    private UUID examVersionQuestionId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "selected_option_ids_json", nullable = false, columnDefinition = "jsonb")
    private String selectedOptionIdsJson;

    @Column(name = "answer_version", nullable = false)
    private long answerVersion;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
    private String idempotencyKey;

    @Column(name = "client_sequence")
    private Long clientSequence;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getAttemptId() { return attemptId; }
    public void setAttemptId(UUID attemptId) { this.attemptId = attemptId; }
    public UUID getExamVersionQuestionId() { return examVersionQuestionId; }
    public void setExamVersionQuestionId(UUID examVersionQuestionId) { this.examVersionQuestionId = examVersionQuestionId; }
    public String getSelectedOptionIdsJson() { return selectedOptionIdsJson; }
    public void setSelectedOptionIdsJson(String selectedOptionIdsJson) { this.selectedOptionIdsJson = selectedOptionIdsJson; }
    public long getAnswerVersion() { return answerVersion; }
    public void setAnswerVersion(long answerVersion) { this.answerVersion = answerVersion; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public Long getClientSequence() { return clientSequence; }
    public void setClientSequence(Long clientSequence) { this.clientSequence = clientSequence; }
    public Instant getRecordedAt() { return recordedAt; }
    public void setRecordedAt(Instant recordedAt) { this.recordedAt = recordedAt; }
}

