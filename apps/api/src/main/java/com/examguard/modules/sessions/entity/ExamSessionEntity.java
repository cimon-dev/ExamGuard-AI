package com.examguard.modules.sessions.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "exam_sessions")
public class ExamSessionEntity {

    @Id
    private UUID id;

    @Column(name = "class_id")
    private UUID classId;

    @Column(name = "exam_version_id", nullable = false)
    private UUID examVersionId;

    @Column(name = "code", nullable = false, unique = true, length = 48)
    private String code;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "checkin_open_at", nullable = false)
    private Instant checkinOpenAt;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;

    @Column(name = "duration_minutes", nullable = false)
    private int durationMinutes;

    @Column(name = "grace_period_seconds", nullable = false)
    private int gracePeriodSeconds = 30;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts = 1;

    @Column(name = "status", nullable = false, length = 24)
    private String status = "DRAFT";

    @Column(name = "active_policy_version_no", nullable = false)
    private int activePolicyVersionNo = 1;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Version
    @Column(name = "version", nullable = false)
    private long version = 0L;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getClassId() { return classId; }
    public void setClassId(UUID classId) { this.classId = classId; }
    public UUID getExamVersionId() { return examVersionId; }
    public void setExamVersionId(UUID examVersionId) { this.examVersionId = examVersionId; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public Instant getCheckinOpenAt() { return checkinOpenAt; }
    public void setCheckinOpenAt(Instant checkinOpenAt) { this.checkinOpenAt = checkinOpenAt; }
    public Instant getStartsAt() { return startsAt; }
    public void setStartsAt(Instant startsAt) { this.startsAt = startsAt; }
    public Instant getEndsAt() { return endsAt; }
    public void setEndsAt(Instant endsAt) { this.endsAt = endsAt; }
    public int getDurationMinutes() { return durationMinutes; }
    public void setDurationMinutes(int durationMinutes) { this.durationMinutes = durationMinutes; }
    public int getGracePeriodSeconds() { return gracePeriodSeconds; }
    public void setGracePeriodSeconds(int gracePeriodSeconds) { this.gracePeriodSeconds = gracePeriodSeconds; }
    public int getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public int getActivePolicyVersionNo() { return activePolicyVersionNo; }
    public void setActivePolicyVersionNo(int activePolicyVersionNo) { this.activePolicyVersionNo = activePolicyVersionNo; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public long getVersion() { return version; }
    public void setVersion(long version) { this.version = version; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}

