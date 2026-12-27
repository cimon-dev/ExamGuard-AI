package com.examguard.modules.control.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "attempt_extensions")
public class AttemptExtensionEntity {

    @Id
    private UUID id;

    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "scope", nullable = false, length = 24)
    private String scope;

    @Column(name = "added_minutes", nullable = false)
    private int addedMinutes;

    @Column(name = "old_deadline_at")
    private Instant oldDeadlineAt;

    @Column(name = "new_deadline_at", nullable = false)
    private Instant newDeadlineAt;

    @Column(name = "reason", nullable = false, length = 500)
    private String reason;

    @Column(name = "actor_id", nullable = false)
    private UUID actorId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getAttemptId() { return attemptId; }
    public void setAttemptId(UUID attemptId) { this.attemptId = attemptId; }
    public UUID getSessionId() { return sessionId; }
    public void setSessionId(UUID sessionId) { this.sessionId = sessionId; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public int getAddedMinutes() { return addedMinutes; }
    public void setAddedMinutes(int addedMinutes) { this.addedMinutes = addedMinutes; }
    public Instant getOldDeadlineAt() { return oldDeadlineAt; }
    public void setOldDeadlineAt(Instant oldDeadlineAt) { this.oldDeadlineAt = oldDeadlineAt; }
    public Instant getNewDeadlineAt() { return newDeadlineAt; }
    public void setNewDeadlineAt(Instant newDeadlineAt) { this.newDeadlineAt = newDeadlineAt; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public UUID getActorId() { return actorId; }
    public void setActorId(UUID actorId) { this.actorId = actorId; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}

