package com.examguard.modules.proctoring.service;

import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.common.web.TraceIdFilter;
import com.examguard.modules.attempts.entity.ExamAttemptEntity;
import com.examguard.modules.attempts.repository.ExamAttemptRepository;
import com.examguard.modules.audit.service.AuditService;
import com.examguard.modules.exams.entity.ExamVersionEntity;
import com.examguard.modules.exams.repository.ExamVersionRepository;
import com.examguard.modules.face.client.AiFaceClient;
import com.examguard.modules.face.client.AiFaceClient.*;
import com.examguard.modules.face.entity.AiInferenceLogEntity;
import com.examguard.modules.face.entity.FaceProfileEntity;
import com.examguard.modules.face.entity.FaceVerificationLogEntity;
import com.examguard.modules.face.entity.ModelRegistryEntity;
import com.examguard.modules.face.repository.AiInferenceLogRepository;
import com.examguard.modules.face.repository.FaceProfileRepository;
import com.examguard.modules.face.repository.FaceVerificationLogRepository;
import com.examguard.modules.face.repository.ModelRegistryRepository;
import com.examguard.modules.face.service.BiometricCryptoService;
import com.examguard.modules.face.service.FaceSettingsReader;
import com.examguard.modules.incidents.service.IncidentService;
import com.examguard.modules.proctoring.dto.ProctoringDtos.*;
import com.examguard.modules.proctoring.entity.*;
import com.examguard.modules.proctoring.repository.*;
import com.examguard.modules.sessions.entity.ExamSessionEntity;
import com.examguard.modules.sessions.entity.ExamSessionPolicyVersionEntity;
import com.examguard.modules.sessions.entity.ExamSessionProctorEntity;
import com.examguard.modules.sessions.entity.ExamSessionStudentEntity;
import com.examguard.modules.sessions.repository.ExamSessionPolicyVersionRepository;
import com.examguard.modules.sessions.repository.ExamSessionProctorRepository;
import com.examguard.modules.sessions.repository.ExamSessionRepository;
import com.examguard.modules.sessions.repository.ExamSessionStudentRepository;
import com.examguard.modules.users.entity.UserEntity;
import com.examguard.modules.users.repository.UserRepository;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.SecurityUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;

/**
 * Browser Proctoring, Continuous AI Monitoring, Anti-False-Positive Filter,
 * Explainable Risk Score Engine & STOMP Realtime Alerts (Master Spec v2 §5.I, §5.J, §9).
 *
 * Principle #5: AI & browser events are advisory signals for human review — NEVER auto-void or auto-convict.
 */
@Service
public class ProctoringService {

    private static final Logger log = LoggerFactory.getLogger(ProctoringService.class);

    private static final Set<String> MONITORABLE_ATTEMPT_STATES = Set.of(
            "IN_PROGRESS", "PAUSED", "INTERRUPTED", "RECONNECTING", "REQUIRES_REVIEW"
    );
    private static final Set<String> VALID_REVIEW_DECISIONS = Set.of(
            "FALSE_POSITIVE", "NORMAL", "NEEDS_FOLLOWUP", "ESCALATE_INCIDENT"
    );
    private static final BigDecimal MAX_RISK_SCORE = new BigDecimal("100.00");

    private final ProctoringEventRepository eventRepository;
    private final ProctoringAlertRepository alertRepository;
    private final ProctoringReviewRepository reviewRepository;
    private final ExamAttemptRepository attemptRepository;
    private final ExamSessionRepository sessionRepository;
    private final ExamSessionStudentRepository sessionStudentRepository;
    private final ExamSessionProctorRepository sessionProctorRepository;
    private final ExamSessionPolicyVersionRepository policyVersionRepository;
    private final ExamVersionRepository examVersionRepository;
    private final UserRepository userRepository;
    private final FaceProfileRepository faceProfileRepository;
    private final ModelRegistryRepository modelRegistryRepository;
    private final FaceVerificationLogRepository faceVerificationLogRepository;
    private final AiInferenceLogRepository aiInferenceLogRepository;
    private final AiFaceClient aiFaceClient;
    private final BiometricCryptoService cryptoService;
    private final FaceSettingsReader settingsReader;
    private final EvidenceService evidenceService;
    private final IncidentService incidentService;
    private final AuditService auditService;
    private final SimpMessagingTemplate messagingTemplate;
    private final TransactionTemplate txTemplate;
    private final ObjectMapper objectMapper;

    public ProctoringService(
            ProctoringEventRepository eventRepository,
            ProctoringAlertRepository alertRepository,
            ProctoringReviewRepository reviewRepository,
            ExamAttemptRepository attemptRepository,
            ExamSessionRepository sessionRepository,
            ExamSessionStudentRepository sessionStudentRepository,
            ExamSessionProctorRepository sessionProctorRepository,
            ExamSessionPolicyVersionRepository policyVersionRepository,
            ExamVersionRepository examVersionRepository,
            UserRepository userRepository,
            FaceProfileRepository faceProfileRepository,
            ModelRegistryRepository modelRegistryRepository,
            FaceVerificationLogRepository faceVerificationLogRepository,
            AiInferenceLogRepository aiInferenceLogRepository,
            AiFaceClient aiFaceClient,
            BiometricCryptoService cryptoService,
            FaceSettingsReader settingsReader,
            EvidenceService evidenceService,
            IncidentService incidentService,
            AuditService auditService,
            SimpMessagingTemplate messagingTemplate,
            PlatformTransactionManager txManager,
            ObjectMapper objectMapper
    ) {
        this.eventRepository = eventRepository;
        this.alertRepository = alertRepository;
        this.reviewRepository = reviewRepository;
        this.attemptRepository = attemptRepository;
        this.sessionRepository = sessionRepository;
        this.sessionStudentRepository = sessionStudentRepository;
        this.sessionProctorRepository = sessionProctorRepository;
        this.policyVersionRepository = policyVersionRepository;
        this.examVersionRepository = examVersionRepository;
        this.userRepository = userRepository;
        this.faceProfileRepository = faceProfileRepository;
        this.modelRegistryRepository = modelRegistryRepository;
        this.faceVerificationLogRepository = faceVerificationLogRepository;
        this.aiInferenceLogRepository = aiInferenceLogRepository;
        this.aiFaceClient = aiFaceClient;
        this.cryptoService = cryptoService;
        this.settingsReader = settingsReader;
        this.evidenceService = evidenceService;
        this.incidentService = incidentService;
        this.auditService = auditService;
        this.messagingTemplate = messagingTemplate;
        this.objectMapper = objectMapper;
        this.txTemplate = new TransactionTemplate(txManager);
        this.txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    }

    // =========================================================================
    // 1. BROWSER PROCTORING EVENTS BATCH (Idempotent by sequenceNo)
    // =========================================================================

    @Transactional
    public BrowserEventsBatchResponse recordBrowserEventsBatch(UUID attemptId, BrowserEventsBatchRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findById(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        if (!attempt.getStudentId().equals(actor.userId())) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "Cannot submit proctoring events for another student");
        }
        if (!MONITORABLE_ATTEMPT_STATES.contains(attempt.getStatus())) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION,
                    "Attempt is no longer active for proctoring: " + attempt.getStatus());
        }

        ExamSessionEntity session = sessionRepository.findById(attempt.getSessionId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Session not found"));
        ProctoringPolicy policy = readPolicy(session);

        Instant now = Instant.now();
        int accepted = 0;
        int deduplicated = 0;
        List<ProctoringAlertEntity> updatedAlerts = new ArrayList<>();
        String latestSignalType = null;

        for (BrowserEventItem item : req.events()) {
            String eventType = item.eventType().trim().toUpperCase(Locale.ROOT);
            if (item.sequenceNo() != null
                    && eventRepository.existsByAttemptIdAndSourceAndSequenceNo(attemptId, "BROWSER", item.sequenceNo())) {
                deduplicated++;
                continue;
            }

            String severity = classifyBrowserSeverity(eventType, item.durationMs(), policy);
            Map<String, Object> meta = new LinkedHashMap<>();
            if (item.metadata() != null) {
                meta.putAll(item.metadata());
            }
            if ("DEVTOOLS_HEURISTIC".equals(eventType) || "RESTRICTED_SHORTCUT".equals(eventType)) {
                meta.put("isHeuristic", true);
                meta.put("disclaimer", "Tín hiệu phụ trợ từ trình duyệt, cần giám thị xem xét.");
            }

            ProctoringEventEntity ev = new ProctoringEventEntity();
            ev.setId(UUID.randomUUID());
            ev.setAttemptId(attemptId);
            ev.setSessionId(session.getId());
            ev.setSource("BROWSER");
            ev.setEventType(eventType);
            ev.setSeverity(severity);
            ev.setClientTimestamp(item.clientTimestamp() != null ? item.clientTimestamp() : now);
            ev.setServerTimestamp(now);
            ev.setDurationMs(item.durationMs());
            ev.setSequenceNo(item.sequenceNo());
            ev.setMetadataJson(writeJson(meta));
            eventRepository.save(ev);
            accepted++;
            latestSignalType = eventType;

            ProctoringAlertEntity alert = evaluateBrowserAlertRule(attempt, session, eventType, severity, policy, now);
            if (alert != null) {
                updatedAlerts.add(alert);
            }
        }

        BigDecimal newRisk = recalculateAndSaveRiskScore(attempt, now);
        if (accepted > 0) {
            broadcastUpdates(session.getId(), attempt, resolveUserDisplayName(actor.userId(), actor.username()), updatedAlerts, latestSignalType, now);
        }

        return new BrowserEventsBatchResponse(attemptId, accepted, deduplicated, updatedAlerts.size(), newRisk, now);
    }

    // =========================================================================
    // 2. CONTINUOUS AI PROCTORING FRAME ANALYSIS (Anti-False-Positive Filter)
    // =========================================================================

    public AiFrameResponse analyzeContinuousAiFrame(UUID attemptId, AiFrameRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findById(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        if (!attempt.getStudentId().equals(actor.userId())) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "Cannot submit AI frame for another student");
        }
        if (!MONITORABLE_ATTEMPT_STATES.contains(attempt.getStatus())) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION,
                    "Attempt is no longer active for proctoring: " + attempt.getStatus());
        }

        ExamSessionEntity session = sessionRepository.findById(attempt.getSessionId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Session not found"));
        ProctoringPolicy policy = readPolicy(session);

        String traceId = currentTraceId();
        long startNs = System.nanoTime();
        AiAnalyzeFrameResponse aiResp;
        try {
            aiResp = aiFaceClient.analyzeFrame(req.imageBase64());
        } catch (AiPayloadTooLargeException ex) {
            throw new AppException(ErrorCode.FILE_TOO_LARGE, "Frame payload exceeds limit");
        } catch (AiServiceUnavailableException ex) {
            int ms = elapsedMs(startNs);
            return Objects.requireNonNull(txTemplate.execute(s ->
                    persistUncheckedFrame(attempt, session, traceId, ms, ex)));
        }

        int latencyMs = aiResp.latencyMs() > 0 ? aiResp.latencyMs() : elapsedMs(startNs);

        // Compute cosine similarity in RAM if 1 face detected & student has active face profile
        Boolean identityMatched = null;
        BigDecimal similarityScore = null;
        BigDecimal thresholdUsed = null;
        ModelRegistryEntity usedModel = resolveModelRegistry(aiResp.modelName(), aiResp.modelVersion());

        if ("OK".equals(aiResp.status()) && aiResp.embedding() != null && aiResp.embedding().length > 0) {
            float[] liveEmbedding = aiResp.embedding();
            float[] storedEmbedding = null;
            try {
                Optional<FaceProfileEntity> profileOpt = faceProfileRepository.findByUserId(actor.userId())
                        .filter(p -> "ACTIVE".equals(p.getStatus()) && p.getEncryptedEmbedding() != null);
                if (profileOpt.isPresent()) {
                    thresholdUsed = settingsReader.getSimilarityThreshold(
                            usedModel != null ? usedModel.getDefaultThreshold() : null);
                    storedEmbedding = cryptoService.decrypt(
                            profileOpt.get().getEncryptedEmbedding(),
                            profileOpt.get().getEncryptionKeyVersion()
                    );
                    double sim = cryptoService.cosineSimilarity(storedEmbedding, liveEmbedding);
                    similarityScore = BigDecimal.valueOf(sim).setScale(4, RoundingMode.HALF_UP);
                    identityMatched = similarityScore.compareTo(thresholdUsed) >= 0;
                }
            } finally {
                Arrays.fill(liveEmbedding, 0.0f);
                if (storedEmbedding != null) {
                    Arrays.fill(storedEmbedding, 0.0f);
                }
            }
        }

        final Boolean finalMatched = identityMatched;
        final BigDecimal finalSim = similarityScore;
        final BigDecimal finalThreshold = thresholdUsed;

        // Reloaded under lock: the student kept working during the AI call, so the first copy may be outdated.
        return Objects.requireNonNull(txTemplate.execute(status -> persistContinuousAiOutcome(
                lockMonitorable(attemptId), session, policy, actor, aiResp, usedModel,
                finalMatched, finalSim, finalThreshold, latencyMs, traceId, req
        )));
    }

    private ExamAttemptEntity lockMonitorable(UUID attemptId) {
        return attemptRepository.findByIdForUpdate(attemptId)
                .filter(a -> MONITORABLE_ATTEMPT_STATES.contains(a.getStatus()))
                .orElseThrow(() -> new AppException(ErrorCode.INVALID_STATE_TRANSITION, "Attempt is no longer active for proctoring"));
    }

    private AiFrameResponse persistContinuousAiOutcome(
            ExamAttemptEntity attempt,
            ExamSessionEntity session,
            ProctoringPolicy policy,
            ExamGuardPrincipal actor,
            AiAnalyzeFrameResponse aiResp,
            ModelRegistryEntity usedModel,
            Boolean identityMatched,
            BigDecimal similarityScore,
            BigDecimal thresholdUsed,
            int latencyMs,
            String traceId,
            AiFrameRequest req
    ) {
        Instant now = Instant.now();
        recordInferenceLog(traceId, "ANALYZE_FRAME", aiResp.modelName(), aiResp.modelVersion(),
                aiResp.status(), 200, latencyMs, "OK".equals(aiResp.status()) ? null : aiResp.status());

        // Inspect previous AI_CONTINUOUS event BEFORE saving current one (anti-false-positive streak check)
        List<ProctoringEventEntity> recentAi = eventRepository.findByAttemptIdAndSourceOrderByServerTimestampDesc(
                attempt.getId(), "AI_CONTINUOUS", PageRequest.of(0, 3));
        String prevEventType = recentAi.isEmpty() ? null : recentAi.get(0).getEventType();

        String eventType;
        String severity;
        boolean triggerAlert = false;
        boolean confirmationRequired = false;
        String alertType = null;
        String alertSeverity = "MEDIUM";
        BigDecimal weight = BigDecimal.ZERO;
        BigDecimal cap = BigDecimal.ZERO;
        String summary = null;

        boolean qualityPassed = aiResp.quality() != null && aiResp.quality().passed();

        if ("OBSTRUCTED".equals(aiResp.status())) {
            eventType = "CAMERA_OBSTRUCTED";
            boolean streak = "CAMERA_OBSTRUCTED".equals(prevEventType) || "NO_FACE".equals(prevEventType);
            severity = streak ? "HIGH" : "LOW";
            if (streak) {
                triggerAlert = true;
                alertType = "CAMERA_OBSTRUCTED";
                alertSeverity = "HIGH";
                weight = new BigDecimal("12.00");
                cap = new BigDecimal("36.00");
                summary = "Camera bị che khuất hoặc quá tối liên tiếp nhiều khung hình.";
            }
        } else if ("NO_FACE".equals(aiResp.status())) {
            eventType = "NO_FACE";
            boolean streak = "NO_FACE".equals(prevEventType) || "CAMERA_OBSTRUCTED".equals(prevEventType);
            severity = streak ? "MEDIUM" : "LOW";
            if (streak) {
                triggerAlert = true;
                alertType = "NO_FACE_PERSISTENT";
                alertSeverity = "HIGH";
                weight = new BigDecimal("10.00");
                cap = new BigDecimal("30.00");
                summary = "Không phát hiện khuôn mặt trong khung hình liên tiếp ≥ 2 lần kiểm tra.";
            }
        } else if ("MULTIPLE_FACES".equals(aiResp.status())) {
            eventType = "MULTIPLE_FACES";
            boolean streak = "MULTIPLE_FACES".equals(prevEventType);
            severity = streak ? "HIGH" : "LOW";
            if (streak) {
                triggerAlert = true;
                alertType = "MULTIPLE_FACES_PERSISTENT";
                alertSeverity = "HIGH";
                weight = new BigDecimal("15.00");
                cap = new BigDecimal("45.00");
                summary = "Phát hiện nhiều hơn một khuôn mặt trong khung hình liên tiếp ≥ 2 lần kiểm tra.";
            }
        } else if (Boolean.FALSE.equals(identityMatched) && qualityPassed) {
            // Identity mismatch with good image quality: require confirmation sample before alerting!
            eventType = "IDENTITY_MISMATCH_SIGNAL";
            boolean streak = "IDENTITY_MISMATCH_SIGNAL".equals(prevEventType);
            severity = streak ? "HIGH" : "LOW";
            if (streak) {
                triggerAlert = true;
                alertType = "IDENTITY_MISMATCH";
                alertSeverity = "HIGH";
                weight = new BigDecimal("18.00");
                cap = new BigDecimal("40.00");
                summary = "Đặc trưng khuôn mặt không khớp mẫu đã đăng ký ở nhiều mẫu chất lượng đạt chuẩn liên tiếp.";
            } else {
                confirmationRequired = true;
            }
        } else {
            eventType = "FACE_OK";
            severity = "INFO";
        }

        // Log continuous face verification metadata when similarity was evaluated
        if (similarityScore != null) {
            FaceVerificationLogEntity vlog = new FaceVerificationLogEntity();
            vlog.setId(UUID.randomUUID());
            vlog.setAttemptId(attempt.getId());
            vlog.setUserId(actor.userId());
            vlog.setPhase("CONTINUOUS");
            vlog.setModelRegistryId(usedModel != null ? usedModel.getId() : null);
            vlog.setSimilarityScore(similarityScore);
            vlog.setThresholdUsed(thresholdUsed);
            vlog.setDecision(Boolean.TRUE.equals(identityMatched) ? "VERIFIED" : "NOT_VERIFIED");
            vlog.setQualityJson(writeJson(aiResp.quality()));
            vlog.setLatencyMs(latencyMs);
            vlog.setTraceId(traceId);
            vlog.setCreatedAt(now);
            faceVerificationLogRepository.save(vlog);
        }

        // Capture private MinIO evidence ONLY when alert is triggered (HIGH/CRITICAL) and policy allows it
        UUID evidenceAssetId = null;
        if (triggerAlert && policy.captureEvidenceOnAlert() && Set.of("HIGH", "CRITICAL").contains(alertSeverity)) {
            EvidenceAssetEntity savedAsset = evidenceService.storeBase64Snapshot(
                    attempt.getId(), session.getId(), "PROCTOR_SNAPSHOT", req.imageBase64());
            if (savedAsset != null) {
                evidenceAssetId = savedAsset.getId();
            }
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("faceCount", aiResp.faceCount());
        meta.put("flags", aiResp.flags() != null ? aiResp.flags() : List.of());
        if (req.triggerReason() != null && !req.triggerReason().isBlank()) {
            meta.put("triggerReason", req.triggerReason().trim());
        }
        if (aiResp.headPose() != null) {
            meta.put("headYaw", aiResp.headPose().yaw());
            meta.put("lookingAway", aiResp.headPose().lookingAway());
        }
        if (similarityScore != null) {
            meta.put("similarityScore", similarityScore);
            meta.put("thresholdUsed", thresholdUsed);
        }

        ProctoringEventEntity ev = new ProctoringEventEntity();
        ev.setId(UUID.randomUUID());
        ev.setAttemptId(attempt.getId());
        ev.setSessionId(session.getId());
        ev.setSource("AI_CONTINUOUS");
        ev.setEventType(eventType);
        ev.setSeverity(severity);
        ev.setServerTimestamp(now);
        ev.setMetadataJson(writeJson(meta));
        ev.setEvidenceAssetId(evidenceAssetId);
        eventRepository.save(ev);

        List<ProctoringAlertEntity> updatedAlerts = new ArrayList<>();
        if (triggerAlert && alertType != null) {
            ProctoringAlertEntity alert = upsertAlert(
                    attempt, session, alertType, alertSeverity, weight, cap, summary, false, evidenceAssetId, now);
            updatedAlerts.add(alert);
        }

        BigDecimal newRisk = recalculateAndSaveRiskScore(attempt, now);
        if (!updatedAlerts.isEmpty() || !"FACE_OK".equals(eventType)) {
            broadcastUpdates(session.getId(), attempt, resolveUserDisplayName(actor.userId(), actor.username()), updatedAlerts, eventType, now);
        }

        return new AiFrameResponse(
                attempt.getId(),
                aiResp.status(),
                aiResp.faceCount(),
                identityMatched,
                confirmationRequired,
                !updatedAlerts.isEmpty(),
                newRisk,
                latencyMs,
                now
        );
    }

    /** Nothing can be said about the student: either the AI is down or their machine sent something unreadable. */
    private AiFrameResponse persistUncheckedFrame(
            ExamAttemptEntity attempt,
            ExamSessionEntity session,
            String traceId,
            int latencyMs,
            AiServiceUnavailableException ex
    ) {
        Instant now = Instant.now();
        String status = ex.isUnreadableImage() ? "UNREADABLE_FRAME" : "SERVICE_UNAVAILABLE";
        recordInferenceLog(traceId, "ANALYZE_FRAME", null, null, status, ex.getHttpStatus(), latencyMs, ex.getErrorCode());

        ProctoringEventEntity ev = new ProctoringEventEntity();
        ev.setId(UUID.randomUUID());
        ev.setAttemptId(attempt.getId());
        ev.setSessionId(session.getId());
        ev.setSource("SYSTEM");
        ev.setEventType(ex.isUnreadableImage() ? "CAMERA_CAPTURE_FAILED" : "AI_CONTINUOUS_UNAVAILABLE");
        ev.setSeverity(ex.isUnreadableImage() ? "LOW" : "INFO");
        ev.setServerTimestamp(now);
        ev.setMetadataJson(writeJson(Map.of("errorCode", ex.getErrorCode())));
        eventRepository.save(ev);

        return new AiFrameResponse(
                attempt.getId(), status, 0, null, false, false, attempt.getRiskScore(), latencyMs, now);
    }

    // =========================================================================
    // 3. PROCTOR MONITORING, TIMELINE & ALERT REVIEW (Human-in-the-loop)
    // =========================================================================

    @Transactional(readOnly = true)
    public List<ProctorSessionItem> listMonitorableSessions() {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        List<ExamSessionEntity> sessions;
        if (actor.hasRole("ADMIN")) {
            sessions = sessionRepository.findAll(Sort.by(Sort.Direction.DESC, "createdAt"));
        } else {
            Set<UUID> ids = new LinkedHashSet<>();
            for (ExamSessionProctorEntity p : sessionProctorRepository.findByUserIdOrderByAssignedAtDesc(actor.userId())) {
                ids.add(p.getSessionId());
            }
            sessions = ids.isEmpty() ? List.of() : sessionRepository.findAllById(ids);
            sessions = sessions.stream()
                    .sorted(Comparator.comparing(ExamSessionEntity::getCreatedAt).reversed())
                    .toList();
        }

        Set<UUID> evIds = new HashSet<>();
        sessions.forEach(s -> evIds.add(s.getExamVersionId()));
        Map<UUID, ExamVersionEntity> evMap = new HashMap<>();
        examVersionRepository.findAllById(evIds).forEach(ev -> evMap.put(ev.getId(), ev));

        List<ProctorSessionItem> items = new ArrayList<>();
        for (ExamSessionEntity s : sessions) {
            long studentCount = sessionStudentRepository.countBySessionIdAndAccessStatusNot(s.getId(), "REMOVED");
            List<ExamAttemptEntity> attempts = attemptRepository.findBySessionIdOrderByCreatedAtDesc(s.getId());
            long activeCount = attempts.stream().filter(a -> MONITORABLE_ATTEMPT_STATES.contains(a.getStatus())).count();
            long openAlerts = alertRepository.findBySessionIdOrderByLastSeenAtDesc(s.getId()).stream()
                    .filter(a -> "OPEN".equals(a.getStatus()) || "ACKNOWLEDGED".equals(a.getStatus()))
                    .count();
            ExamVersionEntity ev = evMap.get(s.getExamVersionId());
            items.add(new ProctorSessionItem(
                    s.getId(), s.getCode(), s.getTitle(),
                    ev != null ? ev.getTitleSnapshot() : s.getTitle(),
                    s.getStatus(), s.getStartsAt(), s.getEndsAt(),
                    studentCount, activeCount, openAlerts
            ));
        }
        return items;
    }

    @Transactional(readOnly = true)
    public SessionMonitorResponse getSessionMonitor(UUID sessionId) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        evidenceService.enforceSessionMonitorScope(actor, sessionId);

        ExamSessionEntity session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Session not found"));

        List<ExamSessionStudentEntity> roster = sessionStudentRepository.findBySessionIdOrderByAssignedAtAsc(sessionId)
                .stream().filter(s -> !"REMOVED".equals(s.getAccessStatus())).toList();
        List<ExamAttemptEntity> attempts = attemptRepository.findBySessionIdOrderByCreatedAtDesc(sessionId);
        List<ProctoringAlertEntity> alerts = alertRepository.findBySessionIdOrderByLastSeenAtDesc(sessionId);

        Map<UUID, ExamAttemptEntity> latestAttemptByStudent = new HashMap<>();
        for (ExamAttemptEntity a : attempts) {
            latestAttemptByStudent.putIfAbsent(a.getStudentId(), a);
        }

        Map<UUID, List<ProctoringAlertEntity>> alertsByAttempt = new HashMap<>();
        for (ProctoringAlertEntity al : alerts) {
            alertsByAttempt.computeIfAbsent(al.getAttemptId(), k -> new ArrayList<>()).add(al);
        }

        Set<UUID> userIds = new HashSet<>();
        roster.forEach(r -> userIds.add(r.getStudentId()));
        Map<UUID, UserEntity> userMap = new HashMap<>();
        userRepository.findAllById(userIds).forEach(u -> userMap.put(u.getId(), u));

        int inProgress = 0;
        int submitted = 0;
        int requiresReview = 0;
        int totalOpenAlerts = 0;

        List<MonitoredStudentItem> studentItems = new ArrayList<>();
        for (ExamSessionStudentEntity st : roster) {
            UserEntity u = userMap.get(st.getStudentId());
            ExamAttemptEntity att = latestAttemptByStudent.get(st.getStudentId());
            String attStatus = att != null ? att.getStatus() : "NOT_STARTED";

            if ("IN_PROGRESS".equals(attStatus) || "PAUSED".equals(attStatus)
                    || "INTERRUPTED".equals(attStatus) || "RECONNECTING".equals(attStatus)) {
                inProgress++;
            } else if ("SUBMITTED".equals(attStatus) || "AUTO_SUBMITTED".equals(attStatus)) {
                submitted++;
            } else if ("REQUIRES_REVIEW".equals(attStatus)) {
                requiresReview++;
            }

            List<ProctoringAlertEntity> attAlerts = att != null ? alertsByAttempt.getOrDefault(att.getId(), List.of()) : List.of();
            int openForStudent = (int) attAlerts.stream()
                    .filter(a -> "OPEN".equals(a.getStatus()) || "ACKNOWLEDGED".equals(a.getStatus()))
                    .count();
            totalOpenAlerts += openForStudent;

            ProctoringAlertEntity newestAlert = attAlerts.isEmpty() ? null : attAlerts.get(0);
            studentItems.add(new MonitoredStudentItem(
                    st.getStudentId(),
                    u != null ? u.getUsername() : "—",
                    (u != null && u.getProfile() != null) ? u.getProfile().getFullName() : "—",
                    (u != null && u.getProfile() != null) ? u.getProfile().getStudentOrStaffCode() : null,
                    st.getAssignedVariantCode(),
                    att != null ? att.getId() : null,
                    attStatus,
                    att != null ? att.getStartedAt() : null,
                    att != null ? att.getDeadlineAt() : null,
                    att != null ? att.getLastHeartbeatAt() : null,
                    att != null ? att.getRiskScore() : BigDecimal.ZERO,
                    openForStudent,
                    newestAlert != null ? newestAlert.getAlertType() : null,
                    newestAlert != null ? newestAlert.getLastSeenAt() : null
            ));
        }

        List<AlertView> recentAlertViews = alerts.stream().limit(30).map(this::toAlertView).toList();

        return new SessionMonitorResponse(
                session.getId(),
                session.getCode(),
                session.getTitle(),
                session.getStatus(),
                inProgress,
                submitted,
                requiresReview,
                totalOpenAlerts,
                studentItems,
                recentAlertViews
        );
    }

    @Transactional(readOnly = true)
    public AttemptProctoringTimelineResponse getAttemptTimeline(UUID attemptId) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findById(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        evidenceService.enforceSessionMonitorScope(actor, attempt.getSessionId());

        UserEntity student = userRepository.findById(attempt.getStudentId()).orElse(null);
        List<AlertView> alerts = alertRepository.findByAttemptIdOrderByLastSeenAtDesc(attemptId)
                .stream().map(this::toAlertView).toList();
        List<EventView> events = eventRepository.findByAttemptIdOrderByServerTimestampDesc(attemptId, PageRequest.of(0, 100))
                .stream().map(this::toEventView).toList();
        List<ProctoringReviewEntity> rawReviews = reviewRepository.findByAttemptIdOrderByCreatedAtDesc(attemptId);

        Set<UUID> reviewerIds = new HashSet<>();
        rawReviews.forEach(r -> reviewerIds.add(r.getReviewerId()));
        Map<UUID, UserEntity> reviewerMap = new HashMap<>();
        userRepository.findAllById(reviewerIds).forEach(u -> reviewerMap.put(u.getId(), u));

        List<ReviewView> reviews = rawReviews.stream().map(r -> {
            UserEntity rev = reviewerMap.get(r.getReviewerId());
            String name = (rev != null && rev.getProfile() != null) ? rev.getProfile().getFullName() : "—";
            return new ReviewView(r.getId(), r.getAlertId(), r.getReviewerId(), name, r.getDecision(), r.getNote(), r.getCreatedAt());
        }).toList();

        return new AttemptProctoringTimelineResponse(
                attempt.getId(),
                attempt.getSessionId(),
                attempt.getStudentId(),
                (student != null && student.getProfile() != null) ? student.getProfile().getFullName() : "—",
                (student != null && student.getProfile() != null) ? student.getProfile().getStudentOrStaffCode() : null,
                attempt.getStatus(),
                attempt.getRiskScore(),
                alerts,
                events,
                reviews
        );
    }

    @Transactional
    public AlertView reviewAlert(UUID alertId, ReviewAlertRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        String decision = req.decision().trim().toUpperCase(Locale.ROOT);
        if (!VALID_REVIEW_DECISIONS.contains(decision)) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Unsupported review decision: " + decision);
        }

        ProctoringAlertEntity alert = alertRepository.findById(alertId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Alert not found"));
        evidenceService.enforceSessionMonitorScope(actor, alert.getSessionId());

        ExamAttemptEntity attempt = attemptRepository.findById(alert.getAttemptId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));

        String prevAlertStatus = alert.getStatus();
        BigDecimal prevRisk = attempt.getRiskScore();
        Instant now = Instant.now();

        String newAlertStatus = switch (decision) {
            case "FALSE_POSITIVE" -> "FALSE_POSITIVE";
            case "NORMAL" -> "ACKNOWLEDGED";
            default -> "CONFIRMED_REVIEW";
        };
        alert.setStatus(newAlertStatus);
        alertRepository.save(alert);

        ProctoringReviewEntity review = new ProctoringReviewEntity();
        review.setId(UUID.randomUUID());
        review.setAlertId(alert.getId());
        review.setAttemptId(attempt.getId());
        review.setReviewerId(actor.userId());
        review.setDecision(decision);
        review.setNote(req.note().trim());
        review.setCreatedAt(now);
        reviewRepository.save(review);

        // Auto-create a real ExamIncident when proctor escalates a proctoring alert!
        if ("ESCALATE_INCIDENT".equals(decision)) {
            incidentService.openSystemIncident(
                    alert.getSessionId(),
                    alert.getAttemptId(),
                    attempt.getStudentId(),
                    "PROCTORING_" + alert.getAlertType(),
                    Set.of("HIGH", "CRITICAL").contains(alert.getSeverity()) ? alert.getSeverity() : "MEDIUM",
                    "Từ cảnh báo giám sát: " + parseMap(alert.getExplanationJson()).getOrDefault("summary", "xem chi tiết cảnh báo"),
                    req.note().trim(),
                    actor.userId()
            );
        }

        // Recalculate attempt risk score immediately (FALSE_POSITIVE subtracts this alert's contribution)
        BigDecimal newRisk = recalculateAndSaveRiskScore(attempt, now);

        auditService.record(
                "PROCTORING_ALERT_REVIEW",
                "PROCTORING_ALERT",
                alert.getId().toString(),
                req.note().trim(),
                Map.of("status", prevAlertStatus, "riskScore", prevRisk),
                Map.of("status", newAlertStatus, "decision", decision, "riskScore", newRisk)
        );

        AlertView view = toAlertView(alert);
        UserEntity student = userRepository.findById(attempt.getStudentId()).orElse(null);
        String studentName = (student != null && student.getProfile() != null) ? student.getProfile().getFullName() : "—";
        publishRealtimeAlert("ALERT_REVIEWED", attempt, studentName, newRisk, view, now);
        publishRealtimeStudentStatus(attempt, newRisk, alert.getAlertType(), now);

        return view;
    }

    // =========================================================================
    // INTERNAL RISK ENGINE & REALTIME HELPERS
    // =========================================================================

    private String classifyBrowserSeverity(String eventType, Integer durationMs, ProctoringPolicy policy) {
        return switch (eventType) {
            case "TAB_HIDDEN", "WINDOW_BLUR" -> (durationMs != null && durationMs >= 10_000) ? "HIGH" : "MEDIUM";
            case "FULLSCREEN_EXIT" -> policy.requireFullscreen() ? "HIGH" : "MEDIUM";
            case "CAMERA_TRACK_ENDED" -> "HIGH";
            case "DEVTOOLS_HEURISTIC" -> "MEDIUM";
            case "COPY", "CUT", "PASTE", "CONTEXT_MENU", "RESTRICTED_SHORTCUT" -> "LOW";
            default -> "INFO";
        };
    }

    private ProctoringAlertEntity evaluateBrowserAlertRule(
            ExamAttemptEntity attempt,
            ExamSessionEntity session,
            String eventType,
            String severity,
            ProctoringPolicy policy,
            Instant now
    ) {
        if ("CAMERA_TRACK_ENDED".equals(eventType)) {
            return upsertAlert(attempt, session, "CAMERA_DISCONNECTED", "HIGH",
                    new BigDecimal("15.00"), new BigDecimal("30.00"),
                    "Luồng camera của thí sinh bị ngắt trong lúc đang làm bài.", false, null, now);
        }
        if ("FULLSCREEN_EXIT".equals(eventType)) {
            long cnt = eventRepository.countByAttemptIdAndEventType(attempt.getId(), "FULLSCREEN_EXIT");
            if (policy.requireFullscreen() || cnt >= 2) {
                return upsertAlert(attempt, session, "FULLSCREEN_EXIT_REPEATED",
                        policy.requireFullscreen() ? "HIGH" : "MEDIUM",
                        new BigDecimal("8.00"), new BigDecimal("24.00"),
                        "Thí sinh thoát chế độ toàn màn hình trong lúc làm bài.", false, null, now);
            }
        }
        if ("TAB_HIDDEN".equals(eventType) || "WINDOW_BLUR".equals(eventType)) {
            long cnt = eventRepository.countByAttemptIdAndEventType(attempt.getId(), "TAB_HIDDEN")
                    + eventRepository.countByAttemptIdAndEventType(attempt.getId(), "WINDOW_BLUR");
            if (cnt >= 2 || "HIGH".equals(severity)) {
                return upsertAlert(attempt, session, "FOCUS_LOSS_REPEATED",
                        cnt >= 4 ? "HIGH" : "MEDIUM",
                        new BigDecimal("7.00"), new BigDecimal("28.00"),
                        "Trình duyệt ghi nhận nhiều lần rời tab hoặc mất tiêu điểm cửa sổ thi.", false, null, now);
            }
        }
        if ("DEVTOOLS_HEURISTIC".equals(eventType)) {
            return upsertAlert(attempt, session, "DEVTOOLS_HEURISTIC", "MEDIUM",
                    new BigDecimal("8.00"), new BigDecimal("16.00"),
                    "Có dấu hiệu mở công cụ nhà phát triển của trình duyệt, cần giám thị xem xét.", true, null, now);
        }
        if (Set.of("COPY", "CUT", "PASTE", "CONTEXT_MENU", "RESTRICTED_SHORTCUT").contains(eventType)) {
            long cnt = eventRepository.countByAttemptIdAndEventType(attempt.getId(), eventType);
            if (cnt >= 3) {
                return upsertAlert(attempt, session, "CLIPBOARD_OR_SHORTCUT_REPEATED", "LOW",
                        new BigDecimal("4.00"), new BigDecimal("12.00"),
                        "Ghi nhận lặp lại thao tác sao chép/dán, chuột phải hoặc phím tắt hạn chế.", true, null, now);
            }
        }
        return null;
    }

    private ProctoringAlertEntity upsertAlert(
            ExamAttemptEntity attempt,
            ExamSessionEntity session,
            String alertType,
            String severity,
            BigDecimal weightPerSignal,
            BigDecimal maxContribution,
            String summary,
            boolean isHeuristic,
            UUID evidenceAssetId,
            Instant now
    ) {
        Optional<ProctoringAlertEntity> existingOpt = alertRepository
                .findFirstByAttemptIdAndAlertTypeAndStatusInOrderByLastSeenAtDesc(
                        attempt.getId(), alertType, List.of("OPEN", "ACKNOWLEDGED"));

        ProctoringAlertEntity alert;
        int nextCount;
        if (existingOpt.isPresent()) {
            alert = existingOpt.get();
            nextCount = alert.getSignalCount() + 1;
            alert.setSignalCount(nextCount);
            alert.setSeverity(maxSeverity(alert.getSeverity(), severity));
            alert.setLastSeenAt(now);
            if (evidenceAssetId != null) {
                alert.setEvidenceAssetId(evidenceAssetId);
            }
        } else {
            alert = new ProctoringAlertEntity();
            alert.setId(UUID.randomUUID());
            alert.setAttemptId(attempt.getId());
            alert.setSessionId(session.getId());
            alert.setAlertType(alertType);
            alert.setSeverity(severity);
            alert.setSignalCount(1);
            alert.setStatus("OPEN");
            alert.setFirstSeenAt(now);
            alert.setLastSeenAt(now);
            alert.setEvidenceAssetId(evidenceAssetId);
            nextCount = 1;
        }

        BigDecimal computed = weightPerSignal.multiply(BigDecimal.valueOf(nextCount)).min(maxContribution)
                .setScale(2, RoundingMode.HALF_UP);
        alert.setRiskContribution(computed);

        Map<String, Object> explanation = new LinkedHashMap<>();
        explanation.put("summary", summary);
        explanation.put("signalType", alertType);
        explanation.put("signalCount", nextCount);
        explanation.put("weight", weightPerSignal);
        explanation.put("cap", maxContribution);
        explanation.put("contribution", computed);
        explanation.put("isHeuristic", isHeuristic);
        explanation.put("advisoryNote", "Tín hiệu bất thường cần giám thị xem xét — hệ thống không tự động kết luận gian lận.");
        alert.setExplanationJson(writeJson(explanation));

        return alertRepository.save(alert);
    }

    private BigDecimal recalculateAndSaveRiskScore(ExamAttemptEntity attempt, Instant now) {
        List<ProctoringAlertEntity> alerts = alertRepository.findByAttemptIdOrderByLastSeenAtDesc(attempt.getId());
        BigDecimal total = BigDecimal.ZERO;
        for (ProctoringAlertEntity a : alerts) {
            if (!"FALSE_POSITIVE".equals(a.getStatus())) {
                total = total.add(a.getRiskContribution());
            }
        }
        BigDecimal capped = total.min(MAX_RISK_SCORE).setScale(2, RoundingMode.HALF_UP);
        attempt.setRiskScore(capped);
        attempt.setUpdatedAt(now);
        attemptRepository.save(attempt);
        return capped;
    }

    private void broadcastUpdates(
            UUID sessionId,
            ExamAttemptEntity attempt,
            String studentName,
            List<ProctoringAlertEntity> updatedAlerts,
            String latestSignalType,
            Instant now
    ) {
        for (ProctoringAlertEntity alert : updatedAlerts) {
            publishRealtimeAlert("ALERT_UPSERT", attempt, studentName, attempt.getRiskScore(), toAlertView(alert), now);
        }
        publishRealtimeStudentStatus(attempt, attempt.getRiskScore(), latestSignalType, now);
    }

    private void publishRealtimeAlert(
            String type,
            ExamAttemptEntity attempt,
            String studentName,
            BigDecimal riskScore,
            AlertView alertView,
            Instant now
    ) {
        try {
            messagingTemplate.convertAndSend(
                    "/topic/sessions/" + attempt.getSessionId() + "/alerts",
                    new RealtimeAlertMessage(type, attempt.getSessionId(), attempt.getId(), attempt.getStudentId(), studentName, riskScore, alertView, now)
            );
        } catch (Exception ex) {
            log.warn("Failed to broadcast WS alert [sessionId={}]: {}", attempt.getSessionId(), ex.getMessage());
        }
    }

    private void publishRealtimeStudentStatus(
            ExamAttemptEntity attempt,
            BigDecimal riskScore,
            String latestSignalType,
            Instant now
    ) {
        try {
            int openAlerts = (int) alertRepository.findByAttemptIdOrderByLastSeenAtDesc(attempt.getId()).stream()
                    .filter(a -> "OPEN".equals(a.getStatus()) || "ACKNOWLEDGED".equals(a.getStatus()))
                    .count();
            messagingTemplate.convertAndSend(
                    "/topic/sessions/" + attempt.getSessionId() + "/student-status",
                    new RealtimeStudentStatusMessage(
                            attempt.getSessionId(), attempt.getId(), attempt.getStudentId(),
                            attempt.getStatus(), riskScore, openAlerts, latestSignalType, now)
            );
        } catch (Exception ex) {
            log.warn("Failed to broadcast WS student-status [sessionId={}]: {}", attempt.getSessionId(), ex.getMessage());
        }
    }

    private record ProctoringPolicy(boolean enableBrowserMonitoring, boolean requireFullscreen,
                                    boolean enableContinuousAi, int aiCheckIntervalSeconds, boolean captureEvidenceOnAlert) {}

    private ProctoringPolicy readPolicy(ExamSessionEntity session) {
        Optional<ExamSessionPolicyVersionEntity> pv = policyVersionRepository
                .findBySessionIdAndVersionNo(session.getId(), session.getActivePolicyVersionNo());
        if (pv.isPresent()) {
            try {
                JsonNode n = objectMapper.readTree(pv.get().getPolicySnapshotJson());
                return new ProctoringPolicy(
                        n.path("enableBrowserMonitoring").asBoolean(true),
                        n.path("requireFullscreen").asBoolean(false),
                        n.path("enableContinuousAi").asBoolean(false),
                        n.path("aiCheckIntervalSeconds").asInt(45),
                        n.path("captureEvidenceOnAlert").asBoolean(false)
                );
            } catch (Exception ignored) {
            }
        }
        return new ProctoringPolicy(true, false, false, 45, false);
    }

    private ModelRegistryEntity resolveModelRegistry(String name, String ver) {
        if (name != null && ver != null) {
            Optional<ModelRegistryEntity> exact = modelRegistryRepository.findByModelNameAndModelVersion(name, ver);
            if (exact.isPresent()) return exact.get();
        }
        return modelRegistryRepository.findFirstByTaskTypeAndActiveTrueOrderByRegisteredAtDesc("FACE_EMBEDDING").orElse(null);
    }

    private void recordInferenceLog(
            String traceId, String task, String modelName, String modelVersion,
            String status, int httpStatus, int latencyMs, String errorCode
    ) {
        AiInferenceLogEntity logEntity = new AiInferenceLogEntity();
        logEntity.setId(UUID.randomUUID());
        logEntity.setTraceId(traceId);
        logEntity.setTask(task);
        logEntity.setModelName(modelName);
        logEntity.setModelVersion(modelVersion);
        logEntity.setStatus(status);
        logEntity.setHttpStatus(httpStatus);
        logEntity.setLatencyMs(latencyMs);
        logEntity.setErrorCode(errorCode);
        logEntity.setCreatedAt(Instant.now());
        aiInferenceLogRepository.save(logEntity);
    }

    private AlertView toAlertView(ProctoringAlertEntity a) {
        return new AlertView(
                a.getId(), a.getAttemptId(), a.getAlertType(), a.getSeverity(),
                a.getSignalCount(), a.getRiskContribution(), parseMap(a.getExplanationJson()),
                a.getStatus(), a.getFirstSeenAt(), a.getLastSeenAt(), a.getEvidenceAssetId()
        );
    }

    private EventView toEventView(ProctoringEventEntity e) {
        return new EventView(
                e.getId(), e.getSource(), e.getEventType(), e.getSeverity(),
                e.getClientTimestamp(), e.getServerTimestamp(), e.getDurationMs(),
                e.getSequenceNo(), parseMap(e.getMetadataJson()), e.getEvidenceAssetId()
        );
    }

    private static String maxSeverity(String a, String b) {
        List<String> order = List.of("INFO", "LOW", "MEDIUM", "HIGH", "CRITICAL");
        return order.indexOf(b) > order.indexOf(a) ? b : a;
    }

    private Map<String, Object> parseMap(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private String resolveUserDisplayName(UUID userId, String fallback) {
        return userRepository.findById(userId)
                .map(u -> (u.getProfile() != null && u.getProfile().getFullName() != null)
                        ? u.getProfile().getFullName()
                        : u.getUsername())
                .orElse(fallback != null ? fallback : "—");
    }

    private String writeJson(Object obj) {
        if (obj == null) return null;
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private static String currentTraceId() {
        String t = MDC.get(TraceIdFilter.MDC_KEY);
        return (t != null && !t.isBlank()) ? t : UUID.randomUUID().toString();
    }

    private static int elapsedMs(long startNs) {
        return (int) Math.max(1L, (System.nanoTime() - startNs) / 1_000_000L);
    }
}
