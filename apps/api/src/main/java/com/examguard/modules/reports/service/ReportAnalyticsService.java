package com.examguard.modules.reports.service;

import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.common.storage.MinioStorageService;
import com.examguard.modules.attempts.entity.ExamAttemptEntity;
import com.examguard.modules.attempts.repository.ExamAttemptRepository;
import com.examguard.modules.audit.entity.AuditLogEntity;
import com.examguard.modules.audit.repository.AuditLogRepository;
import com.examguard.modules.audit.service.AuditService;
import com.examguard.modules.control.entity.AttemptInterventionEntity;
import com.examguard.modules.control.repository.AttemptInterventionRepository;
import com.examguard.modules.exams.entity.ExamQuestionOptionEntity;
import com.examguard.modules.exams.entity.ExamVersionQuestionEntity;
import com.examguard.modules.exams.repository.ExamQuestionOptionRepository;
import com.examguard.modules.exams.repository.ExamVersionQuestionRepository;
import com.examguard.modules.face.entity.FaceVerificationLogEntity;
import com.examguard.modules.face.repository.FaceVerificationLogRepository;
import com.examguard.modules.incidents.entity.ExamIncidentEntity;
import com.examguard.modules.incidents.entity.RecoveryActionEntity;
import com.examguard.modules.incidents.repository.ExamIncidentRepository;
import com.examguard.modules.incidents.repository.RecoveryActionRepository;
import com.examguard.modules.proctoring.entity.ProctoringAlertEntity;
import com.examguard.modules.proctoring.entity.ProctoringEventEntity;
import com.examguard.modules.proctoring.repository.ProctoringAlertRepository;
import com.examguard.modules.proctoring.repository.ProctoringEventRepository;
import com.examguard.modules.proctoring.service.EvidenceService;
import com.examguard.modules.reports.dto.ReportDtos.*;
import com.examguard.modules.reports.entity.ReportExportEntity;
import com.examguard.modules.reports.repository.ReportExportRepository;
import com.examguard.modules.scoring.entity.ExamResultDetailEntity;
import com.examguard.modules.scoring.entity.ExamResultEntity;
import com.examguard.modules.scoring.repository.ExamResultDetailRepository;
import com.examguard.modules.scoring.repository.ExamResultRepository;
import com.examguard.modules.sessions.entity.ExamSessionEntity;
import com.examguard.modules.sessions.repository.ExamSessionRepository;
import com.examguard.modules.sessions.repository.ExamSessionStudentRepository;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.SecurityUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Service
public class ReportAnalyticsService {

    private static final Set<String> VALID_TYPES = Set.of("EXAM_RESULTS", "PROCTORING_SUMMARY", "RECOVERY_REPORT", "AUDIT_EXPORT");
    private static final Set<String> VALID_FORMATS = Set.of("CSV", "XLSX", "PDF");

    private final ExamSessionRepository sessionRepository;
    private final ExamSessionStudentRepository sessionStudentRepository;
    private final ExamAttemptRepository attemptRepository;
    private final ExamResultRepository resultRepository;
    private final ExamResultDetailRepository resultDetailRepository;
    private final ExamVersionQuestionRepository evqRepository;
    private final ExamQuestionOptionRepository eqoRepository;
    private final ProctoringEventRepository proctoringEventRepository;
    private final ProctoringAlertRepository proctoringAlertRepository;
    private final FaceVerificationLogRepository faceVerificationLogRepository;
    private final ExamIncidentRepository incidentRepository;
    private final RecoveryActionRepository recoveryActionRepository;
    private final AttemptInterventionRepository interventionRepository;
    private final AuditLogRepository auditLogRepository;
    private final ReportExportRepository reportExportRepository;
    private final EvidenceService evidenceService;
    private final MinioStorageService storageService;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    public ReportAnalyticsService(
            ExamSessionRepository sessionRepository,
            ExamSessionStudentRepository sessionStudentRepository,
            ExamAttemptRepository attemptRepository,
            ExamResultRepository resultRepository,
            ExamResultDetailRepository resultDetailRepository,
            ExamVersionQuestionRepository evqRepository,
            ExamQuestionOptionRepository eqoRepository,
            ProctoringEventRepository proctoringEventRepository,
            ProctoringAlertRepository proctoringAlertRepository,
            FaceVerificationLogRepository faceVerificationLogRepository,
            ExamIncidentRepository incidentRepository,
            RecoveryActionRepository recoveryActionRepository,
            AttemptInterventionRepository interventionRepository,
            AuditLogRepository auditLogRepository,
            ReportExportRepository reportExportRepository,
            EvidenceService evidenceService,
            MinioStorageService storageService,
            AuditService auditService,
            ObjectMapper objectMapper
    ) {
        this.sessionRepository = sessionRepository;
        this.sessionStudentRepository = sessionStudentRepository;
        this.attemptRepository = attemptRepository;
        this.resultRepository = resultRepository;
        this.resultDetailRepository = resultDetailRepository;
        this.evqRepository = evqRepository;
        this.eqoRepository = eqoRepository;
        this.proctoringEventRepository = proctoringEventRepository;
        this.proctoringAlertRepository = proctoringAlertRepository;
        this.faceVerificationLogRepository = faceVerificationLogRepository;
        this.incidentRepository = incidentRepository;
        this.recoveryActionRepository = recoveryActionRepository;
        this.interventionRepository = interventionRepository;
        this.auditLogRepository = auditLogRepository;
        this.reportExportRepository = reportExportRepository;
        this.evidenceService = evidenceService;
        this.storageService = storageService;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
    }

    // =========================================================================
    // 1. EXAM ANALYTICS REPORT (§5.N)
    // =========================================================================

    @Transactional(readOnly = true)
    public ExamAnalyticsReport getExamAnalytics(UUID sessionId) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamSessionEntity session = findSessionWithScope(sessionId, actor);

        int registered = (int) sessionStudentRepository.findBySessionIdOrderByAssignedAtAsc(sessionId).stream()
                .filter(s -> !"REMOVED".equals(s.getAccessStatus()))
                .count();

        List<ExamAttemptEntity> attempts = attemptRepository.findBySessionIdOrderByCreatedAtDesc(sessionId);
        // Latest non-reset attempt per student
        Map<UUID, ExamAttemptEntity> latestByStudent = new LinkedHashMap<>();
        for (ExamAttemptEntity a : attempts) {
            if ("RESET".equals(a.getStatus())) continue;
            latestByStudent.putIfAbsent(a.getStudentId(), a);
        }

        int attended = latestByStudent.size();
        int submitted = 0;
        int autoSubmitted = 0;
        long totalDurationSecs = 0;
        int durationSamples = 0;

        for (ExamAttemptEntity a : latestByStudent.values()) {
            if ("SUBMITTED".equals(a.getStatus())) submitted++;
            else if ("AUTO_SUBMITTED".equals(a.getStatus())) autoSubmitted++;
            if (a.getStartedAt() != null && a.getSubmittedAt() != null) {
                long secs = Math.max(0L, Duration.between(a.getStartedAt(), a.getSubmittedAt()).getSeconds() - a.getAccumulatedPauseSeconds());
                totalDurationSecs += secs;
                durationSamples++;
            }
        }

        double completionRate = registered > 0 ? round2((submitted + autoSubmitted) * 100.0 / registered) : 0.0;
        long avgDuration = durationSamples > 0 ? totalDurationSecs / durationSamples : 0L;

        List<ExamResultEntity> results = resultRepository.findBySessionIdOrderByScoredAtDesc(sessionId);
        List<BigDecimal> scores = results.stream()
                .map(ExamResultEntity::getFinalScore)
                .filter(Objects::nonNull)
                .sorted()
                .toList();

        BigDecimal mean = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal median = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal min = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal max = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        int passCount = 0;
        int failCount = 0;

        if (!scores.isEmpty()) {
            BigDecimal sum = scores.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
            mean = sum.divide(BigDecimal.valueOf(scores.size()), 2, RoundingMode.HALF_UP);
            int n = scores.size();
            median = (n % 2 == 1)
                    ? scores.get(n / 2).setScale(2, RoundingMode.HALF_UP)
                    : scores.get(n / 2 - 1).add(scores.get(n / 2)).divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
            min = scores.get(0).setScale(2, RoundingMode.HALF_UP);
            max = scores.get(n - 1).setScale(2, RoundingMode.HALF_UP);
        }
        for (ExamResultEntity r : results) {
            if (r.isPassed()) passCount++;
            else failCount++;
        }
        double passRate = results.isEmpty() ? 0.0 : round2(passCount * 100.0 / results.size());

        // Score distribution buckets (normalized to 10-point scale when maxScore > 0)
        int[] bucketCounts = new int[7];
        String[] bucketLabels = {"0 - <2", "2 - <4", "4 - <5", "5 - <6.5", "6.5 - <8", "8 - <9", "9 - 10"};
        for (ExamResultEntity r : results) {
            double normalized = (r.getMaxScore() != null && r.getMaxScore().doubleValue() > 0)
                    ? (r.getFinalScore().doubleValue() * 10.0 / r.getMaxScore().doubleValue())
                    : r.getFinalScore().doubleValue();
            if (normalized < 2.0) bucketCounts[0]++;
            else if (normalized < 4.0) bucketCounts[1]++;
            else if (normalized < 5.0) bucketCounts[2]++;
            else if (normalized < 6.5) bucketCounts[3]++;
            else if (normalized < 8.0) bucketCounts[4]++;
            else if (normalized < 9.0) bucketCounts[5]++;
            else bucketCounts[6]++;
        }
        List<ScoreBucket> distribution = new ArrayList<>();
        for (int i = 0; i < bucketLabels.length; i++) {
            distribution.add(new ScoreBucket(bucketLabels[i], bucketCounts[i]));
        }

        // Per-question difficulty & option selection distribution
        List<ExamVersionQuestionEntity> questions = evqRepository
                .findByExamVersionIdAndVariantCodeOrderByDisplayOrderAsc(session.getExamVersionId(), "M01");
        List<UUID> evqIds = questions.stream().map(ExamVersionQuestionEntity::getId).toList();
        Map<UUID, List<ExamQuestionOptionEntity>> optionsByEvq = new HashMap<>();
        if (!evqIds.isEmpty()) {
            for (ExamQuestionOptionEntity opt : eqoRepository.findByExamVersionQuestionIdInOrderByDisplayOrderAsc(evqIds)) {
                optionsByEvq.computeIfAbsent(opt.getExamVersionQuestionId(), k -> new ArrayList<>()).add(opt);
            }
        }

        Map<UUID, Integer> answeredMap = new HashMap<>();
        Map<UUID, Integer> correctMap = new HashMap<>();
        Map<UUID, Map<UUID, Integer>> optionCountMap = new HashMap<>();

        for (ExamResultEntity r : results) {
            for (ExamResultDetailEntity d : resultDetailRepository.findByResultId(r.getId())) {
                UUID qid = d.getExamVersionQuestionId();
                List<UUID> selected = parseUuidList(d.getSelectedOptionIdsJson());
                if (!selected.isEmpty()) {
                    answeredMap.merge(qid, 1, Integer::sum);
                }
                if (d.isCorrect()) {
                    correctMap.merge(qid, 1, Integer::sum);
                }
                Map<UUID, Integer> oCounts = optionCountMap.computeIfAbsent(qid, k -> new HashMap<>());
                for (UUID oid : selected) {
                    oCounts.merge(oid, 1, Integer::sum);
                }
            }
        }

        List<QuestionAnalyticsItem> qStats = new ArrayList<>();
        int totalResults = results.size();
        for (ExamVersionQuestionEntity q : questions) {
            int ansCnt = answeredMap.getOrDefault(q.getId(), 0);
            int corCnt = correctMap.getOrDefault(q.getId(), 0);
            double diffIdx = totalResults > 0 ? round2((double) corCnt / totalResults) : 0.0;
            Map<UUID, Integer> oCounts = optionCountMap.getOrDefault(q.getId(), Map.of());
            List<OptionSelectionStat> optStats = new ArrayList<>();
            for (ExamQuestionOptionEntity opt : optionsByEvq.getOrDefault(q.getId(), List.of())) {
                int sel = oCounts.getOrDefault(opt.getId(), 0);
                double rate = totalResults > 0 ? round2(sel * 100.0 / totalResults) : 0.0;
                optStats.add(new OptionSelectionStat(opt.getId(), opt.getLabelSnapshot(), opt.isCorrect(), sel, rate));
            }
            qStats.add(new QuestionAnalyticsItem(
                    q.getId(), q.getDisplayOrder(), q.getContentSnapshot(), q.getPoints(),
                    ansCnt, corCnt, diffIdx, optStats
            ));
        }

        return new ExamAnalyticsReport(
                session.getId(), session.getCode(), session.getTitle(), session.getStatus(),
                registered, attended, submitted, autoSubmitted, completionRate,
                mean, median, min, max, passCount, failCount, passRate, avgDuration,
                distribution, qStats
        );
    }

    // =========================================================================
    // 2. PROCTORING ANALYTICS REPORT (3 SEPARATE LAYERS: Events vs Alerts vs Incidents)
    // =========================================================================

    @Transactional(readOnly = true)
    public ProctoringAnalyticsReport getProctoringAnalytics(UUID sessionId) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamSessionEntity session = findSessionWithScope(sessionId, actor);

        List<ExamAttemptEntity> attempts = attemptRepository.findBySessionIdOrderByCreatedAtDesc(sessionId);

        // Layer 1: Raw Proctoring Events
        long rawTotal = 0;
        Map<String, Long> bySource = new TreeMap<>();
        Map<String, Long> byEventType = new TreeMap<>();
        int livenessTotal = 0;
        int livenessVerified = 0;
        int livenessRetry = 0;
        int livenessManual = 0;
        int livenessUnavailable = 0;

        for (ExamAttemptEntity a : attempts) {
            List<ProctoringEventEntity> evs = proctoringEventRepository
                    .findByAttemptIdOrderByServerTimestampDesc(a.getId(), PageRequest.of(0, 500));
            for (ProctoringEventEntity ev : evs) {
                rawTotal++;
                bySource.merge(ev.getSource(), 1L, Long::sum);
                byEventType.merge(ev.getEventType(), 1L, Long::sum);
            }

            List<FaceVerificationLogEntity> vlogs = faceVerificationLogRepository.findByAttemptIdOrderByCreatedAtDesc(a.getId());
            for (FaceVerificationLogEntity vl : vlogs) {
                livenessTotal++;
                switch (vl.getDecision()) {
                    case "VERIFIED" -> livenessVerified++;
                    case "MANUAL_REVIEW" -> livenessManual++;
                    case "SERVICE_UNAVAILABLE" -> livenessUnavailable++;
                    default -> livenessRetry++;
                }
            }
        }

        // Layer 2: Aggregated Proctoring Alerts
        List<ProctoringAlertEntity> alerts = proctoringAlertRepository.findBySessionIdOrderByLastSeenAtDesc(sessionId);
        Map<String, Long> alertsByType = new TreeMap<>();
        Map<String, Long> alertsBySev = new TreeMap<>();
        Map<String, Long> alertsByStatus = new TreeMap<>();
        for (ProctoringAlertEntity al : alerts) {
            alertsByType.merge(al.getAlertType(), 1L, Long::sum);
            alertsBySev.merge(al.getSeverity(), 1L, Long::sum);
            alertsByStatus.merge(al.getStatus(), 1L, Long::sum);
        }

        // Layer 3: Reviewed Incidents
        List<ExamIncidentEntity> incidents = incidentRepository.findBySessionIdOrderByOpenedAtDesc(sessionId);
        Map<String, Long> incByStatus = new TreeMap<>();
        Map<String, Long> incByType = new TreeMap<>();
        for (ExamIncidentEntity inc : incidents) {
            incByStatus.merge(inc.getStatus(), 1L, Long::sum);
            incByType.merge(inc.getIncidentType(), 1L, Long::sum);
        }

        return new ProctoringAnalyticsReport(
                session.getId(), session.getCode(), session.getTitle(),
                rawTotal, bySource, byEventType,
                alerts.size(), alertsByType, alertsBySev, alertsByStatus,
                incidents.size(), incByStatus, incByType,
                new LivenessAnalyticsSummary(livenessTotal, livenessVerified, livenessRetry, livenessManual, livenessUnavailable)
        );
    }

    // =========================================================================
    // 3. INCIDENTS & RECOVERY ANALYTICS REPORT (MTTR + Intervention Counts)
    // =========================================================================

    @Transactional(readOnly = true)
    public RecoveryAnalyticsReport getRecoveryAnalytics(UUID sessionId) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamSessionEntity session = findSessionWithScope(sessionId, actor);

        List<ExamIncidentEntity> incidents = incidentRepository.findBySessionIdOrderByOpenedAtDesc(sessionId);
        long openCount = 0;
        long resolvedCount = 0;
        Map<String, Long> incByType = new TreeMap<>();
        long totalMttrSecs = 0;
        int mttrSamples = 0;

        for (ExamIncidentEntity inc : incidents) {
            incByType.merge(inc.getIncidentType(), 1L, Long::sum);
            if ("RESOLVED".equals(inc.getStatus()) || "CLOSED".equals(inc.getStatus())) {
                resolvedCount++;
            } else {
                openCount++;
            }
            if (inc.getResolvedAt() != null && inc.getOpenedAt() != null) {
                totalMttrSecs += Math.max(0L, Duration.between(inc.getOpenedAt(), inc.getResolvedAt()).getSeconds());
                mttrSamples++;
            }
        }
        double mttrMinutes = mttrSamples > 0 ? round2((totalMttrSecs / 60.0) / mttrSamples) : 0.0;

        List<ExamAttemptEntity> attempts = attemptRepository.findBySessionIdOrderByCreatedAtDesc(sessionId);
        long totalRecovery = 0;
        long successRecovery = 0;
        Map<String, Long> recoveryByType = new TreeMap<>();
        long resumeCount = 0;
        long resetCount = 0;
        long voidCount = 0;
        long extendCount = 0;

        for (ExamAttemptEntity a : attempts) {
            for (RecoveryActionEntity ra : recoveryActionRepository.findByAttemptIdOrderByCreatedAtDesc(a.getId())) {
                totalRecovery++;
                if ("SUCCESS".equalsIgnoreCase(ra.getOutcome())) successRecovery++;
                recoveryByType.merge(ra.getRecoveryType(), 1L, Long::sum);
            }
            for (AttemptInterventionEntity iv : interventionRepository.findByAttemptIdOrderByCreatedAtDesc(a.getId())) {
                switch (iv.getActionType()) {
                    case "RESUME" -> resumeCount++;
                    case "RESET" -> resetCount++;
                    case "VOID" -> voidCount++;
                    case "EXTEND_TIME" -> extendCount++;
                    default -> {
                    }
                }
            }
        }

        double recoverySuccessRate = totalRecovery > 0 ? round2(successRecovery * 100.0 / totalRecovery) : 100.0;

        return new RecoveryAnalyticsReport(
                session.getId(), session.getCode(), session.getTitle(),
                incidents.size(), openCount, resolvedCount, incByType,
                totalRecovery, successRecovery, recoverySuccessRate, recoveryByType,
                mttrMinutes, resumeCount, resetCount, voidCount, extendCount
        );
    }

    // =========================================================================
    // 4. REPORT EXPORTS (CSV / XLSX / PDF stored in MinIO & report_exports)
    // =========================================================================

    @Transactional(readOnly = true)
    public List<ReportExportView> listExports() {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        List<ReportExportEntity> list = actor.hasRole("ADMIN")
                ? reportExportRepository.findTop30ByOrderByCreatedAtDesc()
                : reportExportRepository.findTop30ByRequestedByOrderByCreatedAtDesc(actor.userId());
        return list.stream().map(this::toExportView).toList();
    }

    @Transactional
    public ReportExportView createExport(ExportReportRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        String type = req.reportType().trim().toUpperCase(Locale.ROOT);
        String format = req.format().trim().toUpperCase(Locale.ROOT);
        if (!VALID_TYPES.contains(type) || !VALID_FORMATS.contains(format)) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Unsupported report type or format");
        }
        if (!"AUDIT_EXPORT".equals(type) && req.sessionId() == null) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "sessionId is required for session report exports");
        }
        if ("AUDIT_EXPORT".equals(type) && !actor.hasPermission("AUDIT_READ")) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "AUDIT_READ required for audit export");
        }

        UUID exportId = UUID.randomUUID();
        Instant now = Instant.now();

        ReportExportEntity entity = new ReportExportEntity();
        entity.setId(exportId);
        entity.setReportType(type);
        entity.setFormat(format);
        entity.setFiltersJson(writeJson(req.sessionId() != null ? Map.of("sessionId", req.sessionId().toString()) : Map.of()));
        entity.setStatus("PENDING");
        entity.setRequestedBy(actor.userId());
        entity.setCreatedAt(now);
        reportExportRepository.save(entity);

        try {
            ReportPayload payload = buildExportBytes(type, format, req.sessionId());
            String ext = format.toLowerCase(Locale.ROOT);
            String objectKey = "reports/" + exportId + "." + ext;
            storageService.putPrivateObject(storageService.getAttachmentsBucket(), objectKey, payload.bytes(), payload.mimeType());

            entity.setObjectKey(objectKey);
            entity.setStatus("READY");
            entity.setCompletedAt(Instant.now());
            reportExportRepository.save(entity);

            auditService.record(
                    "REPORT_EXPORTED",
                    "REPORT_EXPORT",
                    exportId.toString(),
                    "Xuất báo cáo " + type + " định dạng " + format,
                    null,
                    Map.of("reportType", type, "format", format, "sessionId", req.sessionId() != null ? req.sessionId().toString() : "ALL")
            );
            return toExportView(entity);
        } catch (AppException ex) {
            entity.setStatus("FAILED");
            reportExportRepository.save(entity);
            throw ex;
        } catch (Exception ex) {
            entity.setStatus("FAILED");
            reportExportRepository.save(entity);
            throw new AppException(ErrorCode.INTERNAL_ERROR, "Failed to generate report export", ex);
        }
    }

    @Transactional(readOnly = true)
    public DownloadPayload downloadExport(UUID exportId) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ReportExportEntity entity = reportExportRepository.findById(exportId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Report export not found"));

        if (!actor.hasRole("ADMIN") && !entity.getRequestedBy().equals(actor.userId())) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "Cannot download another user's report export");
        }
        if (!"READY".equals(entity.getStatus()) || entity.getObjectKey() == null) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Report file is not ready");
        }

        byte[] bytes = storageService.getObjectBytes(storageService.getAttachmentsBucket(), entity.getObjectKey());
        String ext = entity.getFormat().toLowerCase(Locale.ROOT);
        String mime = switch (entity.getFormat()) {
            case "CSV" -> "text/csv; charset=UTF-8";
            case "XLSX" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case "PDF" -> "application/pdf";
            default -> "application/octet-stream";
        };
        String filename = entity.getReportType().toLowerCase(Locale.ROOT) + "-" + entity.getId().toString().substring(0, 8) + "." + ext;
        return new DownloadPayload(bytes, mime, filename);
    }

    private ReportPayload buildExportBytes(String type, String format, UUID sessionId) throws Exception {
        String title;
        List<String> headers;
        List<List<String>> rows = new ArrayList<>();

        switch (type) {
            case "EXAM_RESULTS" -> {
                ExamAnalyticsReport r = getExamAnalytics(sessionId);
                title = "Bao cao ket qua ca thi " + r.sessionCode();
                headers = List.of("Hang muc", "Gia tri", "Chi tiet");
                rows.add(List.of("Ca thi", r.sessionCode(), r.sessionTitle()));
                rows.add(List.of("Dang ky / Du thi / Da nop", r.registeredCount() + " / " + r.attendedCount() + " / " + (r.submittedCount() + r.autoSubmittedCount()), "Ty le hoan thanh: " + r.completionRate() + "%"));
                rows.add(List.of("Diem trung binh / Trung vi", r.meanScore() + " / " + r.medianScore(), "Min: " + r.minScore() + " | Max: " + r.maxScore()));
                rows.add(List.of("Dat / Khong dat", r.passCount() + " / " + r.failCount(), "Ty le dat: " + r.passRate() + "%"));
                for (QuestionAnalyticsItem q : r.questionStats()) {
                    rows.add(List.of("Cau " + q.displayOrder(), "Do kho: " + q.difficultyIndex(), "Dung " + q.correctCount() + " / Tra loi " + q.answeredCount()));
                }
            }
            case "PROCTORING_SUMMARY" -> {
                ProctoringAnalyticsReport r = getProctoringAnalytics(sessionId);
                title = "Bao cao giam sat 3 lop - " + r.sessionCode();
                headers = List.of("Lop du lieu", "Loai", "So luong");
                rows.add(List.of("1. Raw Events", "TONG", String.valueOf(r.rawEventsTotal())));
                r.rawEventsByType().forEach((k, v) -> rows.add(List.of("1. Raw Events", k, String.valueOf(v))));
                rows.add(List.of("2. Proctoring Alerts", "TONG", String.valueOf(r.alertsTotal())));
                r.alertsByType().forEach((k, v) -> rows.add(List.of("2. Proctoring Alerts", k, String.valueOf(v))));
                rows.add(List.of("3. Reviewed Incidents", "TONG", String.valueOf(r.reviewedIncidentsTotal())));
                r.incidentsByStatus().forEach((k, v) -> rows.add(List.of("3. Reviewed Incidents", k, String.valueOf(v))));
            }
            case "RECOVERY_REPORT" -> {
                RecoveryAnalyticsReport r = getRecoveryAnalytics(sessionId);
                title = "Bao cao su co & khoi phuc - " + r.sessionCode();
                headers = List.of("Chi so", "Gia tri", "Ghi chu");
                rows.add(List.of("Tong su co / Dang mo / Da giai quyet", r.totalIncidents() + " / " + r.openIncidents() + " / " + r.resolvedOrClosedIncidents(), "MTTR: " + r.mttrMinutes() + " phut"));
                rows.add(List.of("Thao tac khoi phuc", r.successfulRecoveryActions() + "/" + r.totalRecoveryActions(), "Ty le thanh cong: " + r.recoverySuccessRate() + "%"));
                rows.add(List.of("Can thiep (Extend / Resume / Reset / Void)", r.extendCount() + " / " + r.resumeCount() + " / " + r.resetCount() + " / " + r.voidCount(), "Co luu audit"));
            }
            case "AUDIT_EXPORT" -> {
                title = "Nhat ky kiem toan he thong ExamGuard AI";
                headers = List.of("Thoi gian", "Hanh dong", "Doi tuong", "Vai tro", "Ly do");
                List<AuditLogEntity> logs = auditLogRepository
                        .findAll(PageRequest.of(0, 200, Sort.by(Sort.Direction.DESC, "createdAt"))).getContent();
                for (AuditLogEntity l : logs) {
                    rows.add(List.of(
                            l.getCreatedAt().toString(),
                            l.getActionCode(),
                            l.getEntityType() + ":" + (l.getEntityId() != null ? l.getEntityId() : ""),
                            l.getActorRole() != null ? l.getActorRole() : "",
                            l.getReason() != null ? l.getReason() : ""
                    ));
                }
            }
            default -> throw new AppException(ErrorCode.VALIDATION_FAILED, "Unknown report type");
        }

        return switch (format) {
            case "CSV" -> new ReportPayload(renderCsv(headers, rows), "text/csv; charset=UTF-8");
            case "XLSX" -> new ReportPayload(renderXlsx(title, headers, rows), "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            case "PDF" -> {
                List<String> pdfLines = new ArrayList<>();
                pdfLines.add(String.join(" | ", headers));
                pdfLines.add("------------------------------------------------------------------------------------");
                for (List<String> row : rows) {
                    pdfLines.add(String.join(" | ", row));
                }
                yield new ReportPayload(
                        SimplePdfWriter.renderReport(title, "Generated at " + Instant.now() + " - ExamGuard AI", pdfLines),
                        "application/pdf"
                );
            }
            default -> throw new AppException(ErrorCode.VALIDATION_FAILED, "Unknown export format");
        };
    }

    private byte[] renderCsv(List<String> headers, List<List<String>> rows) {
        StringBuilder sb = new StringBuilder("\uFEFF"); // UTF-8 BOM for Excel
        sb.append(csvLine(headers)).append("\r\n");
        for (List<String> row : rows) {
            sb.append(csvLine(row)).append("\r\n");
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String csvLine(List<String> cols) {
        List<String> escaped = new ArrayList<>(cols.size());
        for (String c : cols) {
            String safe = c == null ? "" : c.replace("\"", "\"\"");
            escaped.add("\"" + safe + "\"");
        }
        return String.join(",", escaped);
    }

    private byte[] renderXlsx(String sheetName, List<String> headers, List<List<String>> rows) throws Exception {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            String cleanSheet = sheetName.replaceAll("[\\\\/?*\\[\\]:]", " ");
            if (cleanSheet.length() > 30) cleanSheet = cleanSheet.substring(0, 30);
            Sheet sheet = wb.createSheet(cleanSheet);

            Font headerFont = wb.createFont();
            headerFont.setBold(true);
            CellStyle headerStyle = wb.createCellStyle();
            headerStyle.setFont(headerFont);

            Row hRow = sheet.createRow(0);
            for (int c = 0; c < headers.size(); c++) {
                Cell cell = hRow.createCell(c);
                cell.setCellValue(headers.get(c));
                cell.setCellStyle(headerStyle);
            }
            for (int r = 0; r < rows.size(); r++) {
                Row row = sheet.createRow(r + 1);
                List<String> vals = rows.get(r);
                for (int c = 0; c < vals.size(); c++) {
                    row.createCell(c).setCellValue(vals.get(c));
                }
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    private ExamSessionEntity findSessionWithScope(UUID sessionId, ExamGuardPrincipal actor) {
        ExamSessionEntity session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam session not found"));
        if (!actor.hasRole("ADMIN") && !session.getCreatedBy().equals(actor.userId())) {
            evidenceService.enforceSessionMonitorScope(actor, sessionId);
        }
        return session;
    }

    private ReportExportView toExportView(ReportExportEntity e) {
        return new ReportExportView(
                e.getId(), e.getReportType(), e.getFormat(), e.getStatus(),
                e.getCreatedAt(), e.getCompletedAt(),
                "/api/v1/reports/exports/" + e.getId() + "/download"
        );
    }

    private List<UUID> parseUuidList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String writeJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private record ReportPayload(byte[] bytes, String mimeType) {}
    public record DownloadPayload(byte[] bytes, String mimeType, String filename) {}
}

