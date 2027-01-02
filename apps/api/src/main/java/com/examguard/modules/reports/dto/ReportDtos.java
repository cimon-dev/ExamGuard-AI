package com.examguard.modules.reports.dto;

import jakarta.validation.constraints.NotBlank;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ReportDtos {
    private ReportDtos() {}

    public record ScoreBucket(String label, int count) {}

    public record OptionSelectionStat(
            UUID optionId,
            String label,
            boolean correct,
            int selectedCount,
            double selectionRate
    ) {}

    public record QuestionAnalyticsItem(
            UUID examVersionQuestionId,
            int displayOrder,
            String content,
            BigDecimal maxPoints,
            int answeredCount,
            int correctCount,
            double difficultyIndex, // correct answers / counted attempts that had the question (0..1)
            List<OptionSelectionStat> optionStats
    ) {}

    public record ExamAnalyticsReport(
            UUID sessionId,
            String sessionCode,
            String sessionTitle,
            String sessionStatus,
            int registeredCount,
            int attendedCount,
            int submittedCount,
            int autoSubmittedCount,
            double completionRate,
            BigDecimal meanScore,
            BigDecimal medianScore,
            BigDecimal minScore,
            BigDecimal maxScore,
            int passCount,
            int failCount,
            double passRate,
            long avgDurationSeconds,
            List<ScoreBucket> scoreDistribution,
            List<QuestionAnalyticsItem> questionStats
    ) {}

    public record LivenessAnalyticsSummary(
            int totalChecks,
            int verifiedCount,
            int retryOrMismatchCount,
            int manualReviewCount,
            int serviceUnavailableCount
    ) {}

    /**
     * Strictly separates 3 proctoring signal layers per Master Spec v2 §5.N:
     * Layer 1: Raw Events | Layer 2: Proctoring Alerts | Layer 3: Reviewed Incidents.
     */
    public record ProctoringAnalyticsReport(
            UUID sessionId,
            String sessionCode,
            String sessionTitle,
            long rawEventsTotal,
            Map<String, Long> rawEventsBySource,
            Map<String, Long> rawEventsByType,
            long alertsTotal,
            Map<String, Long> alertsByType,
            Map<String, Long> alertsBySeverity,
            Map<String, Long> alertsByStatus,
            long reviewedIncidentsTotal,
            Map<String, Long> incidentsByStatus,
            Map<String, Long> incidentsByType,
            LivenessAnalyticsSummary livenessSummary
    ) {}

    public record RecoveryAnalyticsReport(
            UUID sessionId,
            String sessionCode,
            String sessionTitle,
            long totalIncidents,
            long openIncidents,
            long resolvedOrClosedIncidents,
            Map<String, Long> incidentsByType,
            long totalRecoveryActions,
            long successfulRecoveryActions,
            double recoverySuccessRate,
            Map<String, Long> recoveryByType,
            double mttrMinutes,
            long resumeCount,
            long resetCount,
            long voidCount,
            long extendCount
    ) {}

    public record ExportReportRequest(
            @NotBlank String reportType, // EXAM_RESULTS | PROCTORING_SUMMARY | RECOVERY_REPORT | AUDIT_EXPORT
            @NotBlank String format,     // CSV | XLSX | PDF
            UUID sessionId
    ) {}

    public record ReportExportView(
            UUID id,
            String reportType,
            String format,
            String status,
            Instant createdAt,
            Instant completedAt,
            String downloadUrl
    ) {}
}

