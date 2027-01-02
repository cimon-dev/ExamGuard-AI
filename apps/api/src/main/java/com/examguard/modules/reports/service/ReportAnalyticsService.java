package com.examguard.modules.reports.service;

import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.common.storage.MinioStorageService;
import com.examguard.modules.attempts.entity.ExamAttemptEntity;
import com.examguard.modules.attempts.repository.ExamAttemptRepository;
import com.examguard.modules.attempts.service.CountedAttempts;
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
import com.examguard.modules.sessions.service.SessionAccessGuard;
import com.examguard.modules.users.entity.UserEntity;
import com.examguard.modules.users.repository.UserRepository;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.SecurityUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.UnaryOperator;

@Service
public class ReportAnalyticsService {

    private static final Map<String, String> REPORT_NAMES = Map.of(
            "EXAM_RESULTS", "kết quả thi",
            "PROCTORING_SUMMARY", "tổng hợp giám sát",
            "RECOVERY_REPORT", "sự cố và khôi phục",
            "AUDIT_EXPORT", "nhật ký hệ thống");
    private static final Set<String> VALID_TYPES = REPORT_NAMES.keySet();
    private static final Set<String> VALID_FORMATS = Set.of("CSV", "XLSX", "PDF");
    private static final int MAX_AUDIT_ROWS = 200;
    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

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
    private final UserRepository userRepository;
    private final EvidenceService evidenceService;
    private final SessionAccessGuard sessionAccessGuard;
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
            UserRepository userRepository,
            EvidenceService evidenceService,
            SessionAccessGuard sessionAccessGuard,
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
        this.userRepository = userRepository;
        this.evidenceService = evidenceService;
        this.sessionAccessGuard = sessionAccessGuard;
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
        // Scores and the answer key per question: same audience as the results themselves.
        sessionAccessGuard.enforceManage(actor, sessionId);

        List<ExamAttemptEntity> attempts = attemptRepository.findBySessionIdOrderByCreatedAtDesc(sessionId);
        int registered = roster(sessionId, attempts).size();
        int attended = attendees(attempts).size();
        Map<UUID, ExamAttemptEntity> countedByStudent = CountedAttempts.byStudent(attempts);

        int submitted = 0;
        int autoSubmitted = 0;
        long totalDurationSecs = 0;
        int durationSamples = 0;

        for (ExamAttemptEntity a : countedByStudent.values()) {
            if ("SUBMITTED".equals(a.getStatus())) submitted++;
            else if ("AUTO_SUBMITTED".equals(a.getStatus())) autoSubmitted++;
            if (CountedAttempts.isSubmitted(a) && a.getStartedAt() != null && a.getSubmittedAt() != null) {
                long secs = Math.max(0L, Duration.between(a.getStartedAt(), a.getSubmittedAt()).getSeconds() - a.getAccumulatedPauseSeconds());
                totalDurationSecs += secs;
                durationSamples++;
            }
        }

        double completionRate = registered > 0 ? round2((submitted + autoSubmitted) * 100.0 / registered) : 0.0;
        long avgDuration = durationSamples > 0 ? totalDurationSecs / durationSamples : 0L;

        List<ExamResultEntity> results = List.copyOf(countedResults(sessionId, countedByStudent.values()).values());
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

        return new ExamAnalyticsReport(
                session.getId(), session.getCode(), session.getTitle(), session.getStatus(),
                registered, attended, submitted, autoSubmitted, completionRate,
                mean, median, min, max, passCount, failCount, passRate, avgDuration,
                distribution, questionStats(session.getExamVersionId(), results)
        );
    }

    /** A voided attempt still means that the student came, but it counts for nothing else. */
    private static Set<UUID> attendees(List<ExamAttemptEntity> attempts) {
        Set<UUID> studentIds = new HashSet<>();
        attempts.stream().filter(a -> !"RESET".equals(a.getStatus())).forEach(a -> studentIds.add(a.getStudentId()));
        return studentIds;
    }

    /** The students of the session. Someone taken off the list after sitting the exam still belongs to it. */
    private Set<UUID> roster(UUID sessionId, List<ExamAttemptEntity> attempts) {
        Set<UUID> attendees = attendees(attempts);
        Set<UUID> studentIds = new LinkedHashSet<>();
        sessionStudentRepository.findBySessionIdOrderByAssignedAtAsc(sessionId).stream()
                .filter(s -> !"REMOVED".equals(s.getAccessStatus()) || attendees.contains(s.getStudentId()))
                .forEach(s -> studentIds.add(s.getStudentId()));
        return studentIds;
    }

    /** Results that count, by attempt. A reopened attempt keeps its old result, which is not final any more. */
    private Map<UUID, ExamResultEntity> countedResults(UUID sessionId, Collection<ExamAttemptEntity> countedAttempts) {
        Set<UUID> submittedIds = new HashSet<>();
        countedAttempts.stream().filter(CountedAttempts::isSubmitted).forEach(a -> submittedIds.add(a.getId()));
        Map<UUID, ExamResultEntity> byAttempt = new LinkedHashMap<>();
        for (ExamResultEntity result : resultRepository.findBySessionIdOrderByScoredAtDesc(sessionId)) {
            if (submittedIds.contains(result.getAttemptId())) {
                byAttempt.put(result.getAttemptId(), result);
            }
        }
        return byAttempt;
    }

    /** Adds up the answers to a question over all exam variants. Each variant has its own copy of the question. */
    private List<QuestionAnalyticsItem> questionStats(UUID examVersionId, List<ExamResultEntity> results) {
        Map<UUID, ExamVersionQuestionEntity> copies = new LinkedHashMap<>();
        // The copy in the first variant (M01) gives the order and the text to show.
        Map<UUID, ExamVersionQuestionEntity> shownBySource = new LinkedHashMap<>();
        for (ExamVersionQuestionEntity copy : evqRepository.findByExamVersionIdOrderByVariantCodeAscDisplayOrderAsc(examVersionId)) {
            copies.put(copy.getId(), copy);
            shownBySource.putIfAbsent(copy.getSourceQuestionId(), copy);
        }
        if (copies.isEmpty()) {
            return List.of();
        }
        Map<UUID, UUID> sourceByOption = new HashMap<>();
        Map<UUID, List<ExamQuestionOptionEntity>> optionsByCopy = new HashMap<>();
        for (ExamQuestionOptionEntity option : eqoRepository.findByExamVersionQuestionIdInOrderByDisplayOrderAsc(List.copyOf(copies.keySet()))) {
            sourceByOption.put(option.getId(), option.getSourceOptionId());
            optionsByCopy.computeIfAbsent(option.getExamVersionQuestionId(), k -> new ArrayList<>()).add(option);
        }

        Map<UUID, Integer> asked = new HashMap<>();
        Map<UUID, Integer> answered = new HashMap<>();
        Map<UUID, Integer> correct = new HashMap<>();
        Map<UUID, Integer> selectedBySourceOption = new HashMap<>();
        for (ExamResultDetailEntity detail : resultDetailRepository.findByResultIdIn(results.stream().map(ExamResultEntity::getId).toList())) {
            ExamVersionQuestionEntity copy = copies.get(detail.getExamVersionQuestionId());
            if (copy == null) continue;
            UUID source = copy.getSourceQuestionId();
            asked.merge(source, 1, Integer::sum);
            if (detail.isCorrect()) {
                correct.merge(source, 1, Integer::sum);
            }
            List<UUID> selected = parseUuidList(detail.getSelectedOptionIdsJson());
            if (!selected.isEmpty()) {
                answered.merge(source, 1, Integer::sum);
            }
            for (UUID optionId : selected) {
                if (sourceByOption.containsKey(optionId)) {
                    selectedBySourceOption.merge(sourceByOption.get(optionId), 1, Integer::sum);
                }
            }
        }

        List<QuestionAnalyticsItem> stats = new ArrayList<>();
        shownBySource.forEach((source, shown) -> {
            int askedCount = asked.getOrDefault(source, 0);
            int correctCount = correct.getOrDefault(source, 0);
            List<OptionSelectionStat> optionStats = new ArrayList<>();
            for (ExamQuestionOptionEntity option : optionsByCopy.getOrDefault(shown.getId(), List.of())) {
                int selectedCount = selectedBySourceOption.getOrDefault(option.getSourceOptionId(), 0);
                double rate = askedCount > 0 ? round2(selectedCount * 100.0 / askedCount) : 0.0;
                optionStats.add(new OptionSelectionStat(option.getId(), option.getLabelSnapshot(), option.isCorrect(), selectedCount, rate));
            }
            stats.add(new QuestionAnalyticsItem(
                    shown.getId(), shown.getDisplayOrder(), shown.getContentSnapshot(), shown.getPoints(),
                    answered.getOrDefault(source, 0), correctCount,
                    askedCount > 0 ? round2((double) correctCount / askedCount) : 0.0, optionStats));
        });
        return stats;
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
                    "Xuất báo cáo " + REPORT_NAMES.get(type) + " (" + format + ")",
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

    private ReportPayload buildExportBytes(String type, String format, UUID sessionId) throws IOException {
        ReportFile file = switch (type) {
            case "EXAM_RESULTS" -> examResultsFile(sessionId);
            case "PROCTORING_SUMMARY" -> proctoringFile(sessionId);
            case "RECOVERY_REPORT" -> recoveryFile(sessionId);
            case "AUDIT_EXPORT" -> auditFile();
            default -> throw new AppException(ErrorCode.VALIDATION_FAILED, "Unknown report type");
        };
        return switch (format) {
            case "CSV" -> new ReportPayload(file.toCsv(), "text/csv; charset=UTF-8");
            case "XLSX" -> new ReportPayload(file.toXlsx(), "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            case "PDF" -> new ReportPayload(file.toPdf(), "application/pdf");
            default -> throw new AppException(ErrorCode.VALIDATION_FAILED, "Unknown export format");
        };
    }

    private ReportFile examResultsFile(UUID sessionId) {
        ExamAnalyticsReport r = getExamAnalytics(sessionId);
        List<List<Object>> summary = List.of(
                List.of("Thí sinh trong ca", r.registeredCount()),
                List.of("Dự thi", r.attendedCount()),
                List.of("Đã nộp bài", r.submittedCount() + r.autoSubmittedCount()),
                List.of("Tỷ lệ hoàn thành (%)", r.completionRate()),
                List.of("Điểm trung bình", r.meanScore()),
                List.of("Điểm trung vị", r.medianScore()),
                List.of("Điểm thấp nhất", r.minScore()),
                List.of("Điểm cao nhất", r.maxScore()),
                List.of("Đạt", r.passCount()),
                List.of("Không đạt", r.failCount()),
                List.of("Tỷ lệ đạt (%)", r.passRate()),
                List.of("Thời gian làm bài trung bình (phút)", round2(r.avgDurationSeconds() / 60.0)));
        List<List<Object>> distribution = r.scoreDistribution().stream()
                .map(b -> List.<Object>of(b.label(), b.count()))
                .toList();
        List<List<Object>> questions = r.questionStats().stream()
                .map(q -> List.<Object>of(q.displayOrder(), q.content(), q.maxPoints(), q.answeredCount(), q.correctCount(), q.difficultyIndex()))
                .toList();
        return new ReportFile("Kết quả thi — " + r.sessionTitle(), aboutSession(r.sessionCode()), List.of(
                new ReportSection("Kết quả từng thí sinh",
                        List.of("STT", "Mã số", "Họ và tên", "Tài khoản", "Lượt", "Trạng thái", "Điểm", "Thang điểm", "Kết quả", "Nộp lúc"),
                        studentRows(sessionId)),
                new ReportSection("Tổng quan", List.of("Mục", "Giá trị"), summary),
                new ReportSection("Phổ điểm (thang 10)", List.of("Khoảng điểm", "Số bài"), distribution),
                new ReportSection("Thống kê câu hỏi",
                        List.of("Câu", "Nội dung", "Điểm", "Trả lời", "Đúng", "Chỉ số độ khó"), questions)));
    }

    /** Everyone on the list of the session, also those who never came, with the attempt that counts. */
    private List<List<Object>> studentRows(UUID sessionId) {
        List<ExamAttemptEntity> attempts = attemptRepository.findBySessionIdOrderByCreatedAtDesc(sessionId);
        Map<UUID, ExamAttemptEntity> shownByStudent = new HashMap<>(CountedAttempts.byStudent(attempts));
        Map<UUID, ExamResultEntity> results = countedResults(sessionId, shownByStudent.values());
        for (ExamAttemptEntity attempt : attempts) {
            if ("VOIDED".equals(attempt.getStatus())) {
                shownByStudent.putIfAbsent(attempt.getStudentId(), attempt);
            }
        }

        List<UserEntity> students = userRepository.findWithProfileByIdIn(roster(sessionId, attempts)).stream()
                .sorted(Comparator.comparing(ReportAnalyticsService::codeOf, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(UserEntity::getUsername))
                .toList();

        List<List<Object>> rows = new ArrayList<>();
        for (UserEntity student : students) {
            ExamAttemptEntity attempt = shownByStudent.get(student.getId());
            ExamResultEntity result = attempt != null ? results.get(attempt.getId()) : null;
            rows.add(Arrays.asList(
                    rows.size() + 1,
                    codeOf(student),
                    student.getProfile() != null ? student.getProfile().getFullName() : null,
                    student.getUsername(),
                    attempt != null ? attempt.getAttemptNo() : null,
                    ReportLabels.of("attempt", attempt != null ? attempt.getStatus() : "NOT_STARTED"),
                    result != null ? result.getFinalScore() : null,
                    result != null ? result.getMaxScore() : null,
                    result != null ? (result.isPassed() ? "Đạt" : "Không đạt") : null,
                    attempt != null && attempt.getSubmittedAt() != null ? DATE_TIME.format(attempt.getSubmittedAt()) : null));
        }
        return rows;
    }

    private static String codeOf(UserEntity user) {
        return user.getProfile() != null ? user.getProfile().getStudentOrStaffCode() : null;
    }

    private ReportFile proctoringFile(UUID sessionId) {
        ProctoringAnalyticsReport r = getProctoringAnalytics(sessionId);
        LivenessAnalyticsSummary face = r.livenessSummary();
        return new ReportFile("Tổng hợp giám sát — " + r.sessionTitle(), aboutSession(r.sessionCode()), List.of(
                countSection("Sự kiện ghi nhận", "Sự kiện", r.rawEventsByType(), r.rawEventsTotal(), code -> ReportLabels.of("event", code)),
                countSection("Cảnh báo", "Loại cảnh báo", r.alertsByType(), r.alertsTotal(), code -> ReportLabels.of("alert", code)),
                countSection("Kết quả xem xét cảnh báo", "Trạng thái", r.alertsByStatus(), r.alertsTotal(), code -> ReportLabels.of("alertStatus", code)),
                countSection("Sự cố theo loại", "Loại sự cố", r.incidentsByType(), r.reviewedIncidentsTotal(), ReportLabels::incidentType),
                countSection("Sự cố theo trạng thái", "Trạng thái", r.incidentsByStatus(), r.reviewedIncidentsTotal(), code -> ReportLabels.of("incidentStatus", code)),
                new ReportSection("Xác thực khuôn mặt", List.of("Kết quả", "Số lần"), List.of(
                        List.of("Đã xác thực", face.verifiedCount()),
                        List.of("Chưa đạt, phải thử lại", face.retryOrMismatchCount()),
                        List.of("Chuyển giám thị duyệt", face.manualReviewCount()),
                        List.of("Dịch vụ gián đoạn", face.serviceUnavailableCount()),
                        List.of("Tổng", face.totalChecks())))));
    }

    private ReportFile recoveryFile(UUID sessionId) {
        RecoveryAnalyticsReport r = getRecoveryAnalytics(sessionId);
        List<List<Object>> summary = List.of(
                List.of("Tổng sự cố", r.totalIncidents()),
                List.of("Đang mở", r.openIncidents()),
                List.of("Đã khắc phục hoặc đóng", r.resolvedOrClosedIncidents()),
                List.of("Thời gian khắc phục trung bình (phút)", r.mttrMinutes()),
                List.of("Thao tác khôi phục", r.totalRecoveryActions()),
                List.of("Khôi phục thành công", r.successfulRecoveryActions()),
                List.of("Tỷ lệ khôi phục thành công (%)", r.recoverySuccessRate()),
                List.of("Gia hạn giờ", r.extendCount()),
                List.of("Tiếp tục lượt thi", r.resumeCount()),
                List.of("Đặt lại lượt thi", r.resetCount()),
                List.of("Hủy lượt thi", r.voidCount()));
        return new ReportFile("Sự cố và khôi phục — " + r.sessionTitle(), aboutSession(r.sessionCode()), List.of(
                new ReportSection("Tổng quan", List.of("Mục", "Giá trị"), summary),
                countSection("Sự cố theo loại", "Loại sự cố", r.incidentsByType(), r.totalIncidents(), ReportLabels::incidentType),
                countSection("Khôi phục theo loại", "Thao tác", r.recoveryByType(), r.totalRecoveryActions(), code -> ReportLabels.of("recovery", code))));
    }

    private ReportFile auditFile() {
        List<AuditLogEntity> logs = auditLogRepository
                .findAll(PageRequest.of(0, MAX_AUDIT_ROWS, Sort.by(Sort.Direction.DESC, "createdAt"))).getContent();
        Map<UUID, String> usernames = new HashMap<>();
        userRepository.findAllById(logs.stream().map(AuditLogEntity::getActorId).filter(Objects::nonNull).distinct().toList())
                .forEach(user -> usernames.put(user.getId(), user.getUsername()));
        List<List<Object>> rows = new ArrayList<>();
        for (AuditLogEntity log : logs) {
            rows.add(Arrays.asList(
                    DATE_TIME.format(log.getCreatedAt()),
                    log.getActorId() != null ? usernames.get(log.getActorId()) : null,
                    ReportLabels.of("role", log.getActorRole() != null ? log.getActorRole() : "SYSTEM"),
                    ReportLabels.of("action", log.getActionCode()),
                    ReportLabels.of("entity", log.getEntityType()),
                    log.getEntityId(),
                    log.getReason()));
        }
        return new ReportFile("Nhật ký hệ thống", List.of(exportedAt()), List.of(new ReportSection(
                MAX_AUDIT_ROWS + " thao tác gần nhất",
                List.of("Thời gian", "Tài khoản", "Vai trò", "Hành động", "Đối tượng", "Mã đối tượng", "Lý do"), rows)));
    }

    /** Several codes can share one name, so their counts are added up. */
    private static ReportSection countSection(String title, String header, Map<String, Long> counts, long total, UnaryOperator<String> labelOf) {
        Map<String, Long> byLabel = new LinkedHashMap<>();
        counts.forEach((code, count) -> byLabel.merge(labelOf.apply(code), count, Long::sum));
        List<List<Object>> rows = new ArrayList<>();
        byLabel.forEach((label, count) -> rows.add(List.of(label, count)));
        if (!rows.isEmpty()) {
            rows.add(List.of("Tổng", total));
        }
        return new ReportSection(title, List.of(header, "Số lượng"), rows);
    }

    private static List<List<Object>> aboutSession(String sessionCode) {
        return List.of(List.of("Mã ca thi", sessionCode), exportedAt());
    }

    private static List<Object> exportedAt() {
        return List.of("Xuất lúc", DATE_TIME.format(Instant.now()));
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

