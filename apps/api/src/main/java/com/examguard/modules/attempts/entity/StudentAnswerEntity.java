package com.examguard.modules.attempts.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "student_answers")
public class StudentAnswerEntity {

    @Id
    private UUID id;

    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;

    @Column(name = "exam_version_question_id", nullable = false)
    private UUID examVersionQuestionId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "selected_option_ids_json", nullable = false, columnDefinition = "jsonb")
    private String selectedOptionIdsJson = "[]";

    @Column(name = "answer_version", nullable = false)
    private long answerVersion = 1L;

    @Column(name = "last_idempotency_key", length = 128)
    private String lastIdempotencyKey;

    @Column(name = "saved_at", nullable = false)
    private Instant savedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version = 0L;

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
    public String getLastIdempotencyKey() { return lastIdempotencyKey; }
    public void setLastIdempotencyKey(String lastIdempotencyKey) { this.lastIdempotencyKey = lastIdempotencyKey; }
    public Instant getSavedAt() { return savedAt; }
    public void setSavedAt(Instant savedAt) { this.savedAt = savedAt; }
    public long getVersion() { return version; }
    public void setVersion(long version) { this.version = version; }
}

