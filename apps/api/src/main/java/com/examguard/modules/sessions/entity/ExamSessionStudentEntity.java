package com.examguard.modules.sessions.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "exam_session_students")
public class ExamSessionStudentEntity {

    @Id
    private UUID id;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "access_status", nullable = false, length = 24)
    private String accessStatus = "ALLOWED";

    /** Status to give back on unlock; NULL while the student is not locked. */
    @Column(name = "status_before_lock", length = 24)
    private String statusBeforeLock;

    @Column(name = "assigned_variant_code", nullable = false, length = 16)
    private String assignedVariantCode = "M01";

    @Column(name = "assigned_at", nullable = false)
    private Instant assignedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getSessionId() { return sessionId; }
    public void setSessionId(UUID sessionId) { this.sessionId = sessionId; }
    public UUID getStudentId() { return studentId; }
    public void setStudentId(UUID studentId) { this.studentId = studentId; }
    public String getAccessStatus() { return accessStatus; }
    public void setAccessStatus(String accessStatus) { this.accessStatus = accessStatus; }
    public String getStatusBeforeLock() { return statusBeforeLock; }
    public void setStatusBeforeLock(String statusBeforeLock) { this.statusBeforeLock = statusBeforeLock; }
    public String getAssignedVariantCode() { return assignedVariantCode; }
    public void setAssignedVariantCode(String assignedVariantCode) { this.assignedVariantCode = assignedVariantCode; }
    public Instant getAssignedAt() { return assignedAt; }
    public void setAssignedAt(Instant assignedAt) { this.assignedAt = assignedAt; }
}

