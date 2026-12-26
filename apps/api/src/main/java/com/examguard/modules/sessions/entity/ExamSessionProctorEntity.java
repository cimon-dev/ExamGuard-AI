package com.examguard.modules.sessions.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "exam_session_proctors")
public class ExamSessionProctorEntity {

    @Id
    private UUID id;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "role_type", nullable = false, length = 24)
    private String roleType = "PROCTOR";

    @Column(name = "can_extend_time", nullable = false)
    private boolean canExtendTime = false;

    @Column(name = "can_pause_resume", nullable = false)
    private boolean canPauseResume = false;

    @Column(name = "assigned_at", nullable = false)
    private Instant assignedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getSessionId() { return sessionId; }
    public void setSessionId(UUID sessionId) { this.sessionId = sessionId; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public String getRoleType() { return roleType; }
    public void setRoleType(String roleType) { this.roleType = roleType; }
    public boolean isCanExtendTime() { return canExtendTime; }
    public void setCanExtendTime(boolean canExtendTime) { this.canExtendTime = canExtendTime; }
    public boolean isCanPauseResume() { return canPauseResume; }
    public void setCanPauseResume(boolean canPauseResume) { this.canPauseResume = canPauseResume; }
    public Instant getAssignedAt() { return assignedAt; }
    public void setAssignedAt(Instant assignedAt) { this.assignedAt = assignedAt; }
}

