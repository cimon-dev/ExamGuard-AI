package com.examguard.modules.attempts.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "exam_attempts")
public class ExamAttemptEntity {

    @Id
    private UUID id;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "exam_version_id", nullable = false)
    private UUID examVersionId;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "attempt_no", nullable = false)
    private int attemptNo = 1;

    @Column(name = "previous_attempt_id")
    private UUID previousAttemptId;

    @Column(name = "status", nullable = false, length = 32)
    private String status = "NOT_STARTED";

    @Column(name = "checked_in_at")
    private Instant checkedInAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "deadline_at")
    private Instant deadlineAt;

    @Column(name = "paused_at")
    private Instant pausedAt;

    /** True when the whole session was paused, false when this student was paused on their own. */
    @Column(name = "paused_with_session", nullable = false)
    private boolean pausedWithSession = false;

    @Column(name = "accumulated_pause_seconds", nullable = false)
    private int accumulatedPauseSeconds = 0;

    @Column(name = "extended_seconds", nullable = false)
    private int extendedSeconds = 0;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "submission_type", length = 24)
    private String submissionType;

    @Column(name = "last_heartbeat_at")
    private Instant lastHeartbeatAt;

    @Column(name = "risk_score", nullable = false, precision = 5, scale = 2)
    private BigDecimal riskScore = BigDecimal.ZERO;

    /** Set while a teacher is waiting for the student to re-verify their face mid-exam. */
    @Column(name = "reverify_requested_at")
    private Instant reverifyRequestedAt;

    @Column(name = "reverify_reason", length = 500)
    private String reverifyReason;

    @Version
    @Column(name = "version", nullable = false)
    private long version = 0L;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getSessionId() { return sessionId; }
    public void setSessionId(UUID sessionId) { this.sessionId = sessionId; }
    public UUID getExamVersionId() { return examVersionId; }
    public void setExamVersionId(UUID examVersionId) { this.examVersionId = examVersionId; }
    public UUID getStudentId() { return studentId; }
    public void setStudentId(UUID studentId) { this.studentId = studentId; }
    public int getAttemptNo() { return attemptNo; }
    public void setAttemptNo(int attemptNo) { this.attemptNo = attemptNo; }
    public UUID getPreviousAttemptId() { return previousAttemptId; }
    public void setPreviousAttemptId(UUID previousAttemptId) { this.previousAttemptId = previousAttemptId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Instant getCheckedInAt() { return checkedInAt; }
    public void setCheckedInAt(Instant checkedInAt) { this.checkedInAt = checkedInAt; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getDeadlineAt() { return deadlineAt; }
    public void setDeadlineAt(Instant deadlineAt) { this.deadlineAt = deadlineAt; }
    public Instant getPausedAt() { return pausedAt; }
    public void setPausedAt(Instant pausedAt) { this.pausedAt = pausedAt; }
    public boolean isPausedWithSession() { return pausedWithSession; }
    public void setPausedWithSession(boolean pausedWithSession) { this.pausedWithSession = pausedWithSession; }
    public int getAccumulatedPauseSeconds() { return accumulatedPauseSeconds; }
    public void setAccumulatedPauseSeconds(int accumulatedPauseSeconds) { this.accumulatedPauseSeconds = accumulatedPauseSeconds; }
    public int getExtendedSeconds() { return extendedSeconds; }
    public void setExtendedSeconds(int extendedSeconds) { this.extendedSeconds = extendedSeconds; }
    public Instant getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(Instant submittedAt) { this.submittedAt = submittedAt; }
    public String getSubmissionType() { return submissionType; }
    public void setSubmissionType(String submissionType) { this.submissionType = submissionType; }
    public Instant getLastHeartbeatAt() { return lastHeartbeatAt; }
    public void setLastHeartbeatAt(Instant lastHeartbeatAt) { this.lastHeartbeatAt = lastHeartbeatAt; }
    public BigDecimal getRiskScore() { return riskScore; }
    public void setRiskScore(BigDecimal riskScore) { this.riskScore = riskScore; }
    public Instant getReverifyRequestedAt() { return reverifyRequestedAt; }
    public void setReverifyRequestedAt(Instant reverifyRequestedAt) { this.reverifyRequestedAt = reverifyRequestedAt; }
    public String getReverifyReason() { return reverifyReason; }
    public void setReverifyReason(String reverifyReason) { this.reverifyReason = reverifyReason; }
    public long getVersion() { return version; }
    public void setVersion(long version) { this.version = version; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}

