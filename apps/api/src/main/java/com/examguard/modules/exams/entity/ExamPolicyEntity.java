package com.examguard.modules.exams.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "exam_policies")
public class ExamPolicyEntity {

    @Id
    private UUID id;

    @Column(name = "name", nullable = false, unique = true, length = 160)
    private String name;

    @Column(name = "allow_back_navigation", nullable = false)
    private boolean allowBackNavigation = true;

    @Column(name = "allow_review_before_submit", nullable = false)
    private boolean allowReviewBeforeSubmit = true;

    @Column(name = "require_face_verification", nullable = false)
    private boolean requireFaceVerification = true;

    @Column(name = "require_liveness", nullable = false)
    private boolean requireLiveness = true;

    @Column(name = "enable_continuous_ai", nullable = false)
    private boolean enableContinuousAi = true;

    @Column(name = "ai_check_interval_seconds", nullable = false)
    private int aiCheckIntervalSeconds = 45;

    @Column(name = "enable_browser_monitoring", nullable = false)
    private boolean enableBrowserMonitoring = true;

    @Column(name = "require_fullscreen", nullable = false)
    private boolean requireFullscreen = true;

    @Column(name = "allow_reconnect_resume", nullable = false)
    private boolean allowReconnectResume = true;

    @Column(name = "max_reconnect_grace_seconds", nullable = false)
    private int maxReconnectGraceSeconds = 300;

    @Column(name = "auto_submit_on_timeout", nullable = false)
    private boolean autoSubmitOnTimeout = true;

    @Column(name = "result_release_mode", nullable = false, length = 32)
    private String resultReleaseMode = "MANUAL_PUBLISH";

    @Column(name = "capture_evidence_on_alert", nullable = false)
    private boolean captureEvidenceOnAlert = true;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public boolean isAllowBackNavigation() { return allowBackNavigation; }
    public void setAllowBackNavigation(boolean allowBackNavigation) { this.allowBackNavigation = allowBackNavigation; }
    public boolean isAllowReviewBeforeSubmit() { return allowReviewBeforeSubmit; }
    public void setAllowReviewBeforeSubmit(boolean allowReviewBeforeSubmit) { this.allowReviewBeforeSubmit = allowReviewBeforeSubmit; }
    public boolean isRequireFaceVerification() { return requireFaceVerification; }
    public void setRequireFaceVerification(boolean requireFaceVerification) { this.requireFaceVerification = requireFaceVerification; }
    public boolean isRequireLiveness() { return requireLiveness; }
    public void setRequireLiveness(boolean requireLiveness) { this.requireLiveness = requireLiveness; }
    public boolean isEnableContinuousAi() { return enableContinuousAi; }
    public void setEnableContinuousAi(boolean enableContinuousAi) { this.enableContinuousAi = enableContinuousAi; }
    public int getAiCheckIntervalSeconds() { return aiCheckIntervalSeconds; }
    public void setAiCheckIntervalSeconds(int aiCheckIntervalSeconds) { this.aiCheckIntervalSeconds = aiCheckIntervalSeconds; }
    public boolean isEnableBrowserMonitoring() { return enableBrowserMonitoring; }
    public void setEnableBrowserMonitoring(boolean enableBrowserMonitoring) { this.enableBrowserMonitoring = enableBrowserMonitoring; }
    public boolean isRequireFullscreen() { return requireFullscreen; }
    public void setRequireFullscreen(boolean requireFullscreen) { this.requireFullscreen = requireFullscreen; }
    public boolean isAllowReconnectResume() { return allowReconnectResume; }
    public void setAllowReconnectResume(boolean allowReconnectResume) { this.allowReconnectResume = allowReconnectResume; }
    public int getMaxReconnectGraceSeconds() { return maxReconnectGraceSeconds; }
    public void setMaxReconnectGraceSeconds(int maxReconnectGraceSeconds) { this.maxReconnectGraceSeconds = maxReconnectGraceSeconds; }
    public boolean isAutoSubmitOnTimeout() { return autoSubmitOnTimeout; }
    public void setAutoSubmitOnTimeout(boolean autoSubmitOnTimeout) { this.autoSubmitOnTimeout = autoSubmitOnTimeout; }
    public String getResultReleaseMode() { return resultReleaseMode; }
    public void setResultReleaseMode(String resultReleaseMode) { this.resultReleaseMode = resultReleaseMode; }
    public boolean isCaptureEvidenceOnAlert() { return captureEvidenceOnAlert; }
    public void setCaptureEvidenceOnAlert(boolean captureEvidenceOnAlert) { this.captureEvidenceOnAlert = captureEvidenceOnAlert; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}

