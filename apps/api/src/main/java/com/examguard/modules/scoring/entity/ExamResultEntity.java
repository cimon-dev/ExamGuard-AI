package com.examguard.modules.scoring.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.DynamicUpdate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Only changed columns are written, so publishing or hiding a score never undoes a concurrent re-grading. */
@Entity
@DynamicUpdate
@Table(name = "exam_results")
public class ExamResultEntity {

    @Id
    private UUID id;

    @Column(name = "attempt_id", nullable = false, unique = true)
    private UUID attemptId;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "exam_version_id", nullable = false)
    private UUID examVersionId;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "current_revision_no", nullable = false)
    private int currentRevisionNo = 1;

    @Column(name = "raw_score", nullable = false, precision = 7, scale = 2)
    private BigDecimal rawScore = BigDecimal.ZERO;

    @Column(name = "final_score", nullable = false, precision = 7, scale = 2)
    private BigDecimal finalScore = BigDecimal.ZERO;

    @Column(name = "max_score", nullable = false, precision = 7, scale = 2)
    private BigDecimal maxScore = BigDecimal.ZERO;

    @Column(name = "passed", nullable = false)
    private boolean passed = false;

    @Column(name = "is_published", nullable = false)
    private boolean published = false;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "scored_at", nullable = false)
    private Instant scoredAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getAttemptId() { return attemptId; }
    public void setAttemptId(UUID attemptId) { this.attemptId = attemptId; }
    public UUID getSessionId() { return sessionId; }
    public void setSessionId(UUID sessionId) { this.sessionId = sessionId; }
    public UUID getExamVersionId() { return examVersionId; }
    public void setExamVersionId(UUID examVersionId) { this.examVersionId = examVersionId; }
    public UUID getStudentId() { return studentId; }
    public void setStudentId(UUID studentId) { this.studentId = studentId; }
    public int getCurrentRevisionNo() { return currentRevisionNo; }
    public void setCurrentRevisionNo(int currentRevisionNo) { this.currentRevisionNo = currentRevisionNo; }
    public BigDecimal getRawScore() { return rawScore; }
    public void setRawScore(BigDecimal rawScore) { this.rawScore = rawScore; }
    public BigDecimal getFinalScore() { return finalScore; }
    public void setFinalScore(BigDecimal finalScore) { this.finalScore = finalScore; }
    public BigDecimal getMaxScore() { return maxScore; }
    public void setMaxScore(BigDecimal maxScore) { this.maxScore = maxScore; }
    public boolean isPassed() { return passed; }
    public void setPassed(boolean passed) { this.passed = passed; }
    public boolean isPublished() { return published; }
    public void setPublished(boolean published) { this.published = published; }
    public Instant getPublishedAt() { return publishedAt; }
    public void setPublishedAt(Instant publishedAt) { this.publishedAt = publishedAt; }
    public Instant getScoredAt() { return scoredAt; }
    public void setScoredAt(Instant scoredAt) { this.scoredAt = scoredAt; }
}

