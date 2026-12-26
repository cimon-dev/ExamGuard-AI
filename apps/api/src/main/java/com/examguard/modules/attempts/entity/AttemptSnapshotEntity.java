package com.examguard.modules.attempts.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "attempt_snapshots")
public class AttemptSnapshotEntity {

    @Id
    private UUID id;

    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;

    @Column(name = "snapshot_type", nullable = false, length = 24)
    private String snapshotType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "answers_snapshot_json", nullable = false, columnDefinition = "jsonb")
    private String answersSnapshotJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "timer_snapshot_json", nullable = false, columnDefinition = "jsonb")
    private String timerSnapshotJson;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getAttemptId() { return attemptId; }
    public void setAttemptId(UUID attemptId) { this.attemptId = attemptId; }
    public String getSnapshotType() { return snapshotType; }
    public void setSnapshotType(String snapshotType) { this.snapshotType = snapshotType; }
    public String getAnswersSnapshotJson() { return answersSnapshotJson; }
    public void setAnswersSnapshotJson(String answersSnapshotJson) { this.answersSnapshotJson = answersSnapshotJson; }
    public String getTimerSnapshotJson() { return timerSnapshotJson; }
    public void setTimerSnapshotJson(String timerSnapshotJson) { this.timerSnapshotJson = timerSnapshotJson; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}

