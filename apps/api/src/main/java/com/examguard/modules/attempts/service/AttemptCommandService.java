package com.examguard.modules.attempts.service;

import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.modules.audit.service.AuditService;
import com.examguard.modules.incidents.service.IncidentService;
import com.examguard.modules.attempts.dto.AttemptDtos.*;
import com.examguard.modules.attempts.entity.*;
import com.examguard.modules.attempts.repository.*;
import com.examguard.modules.exams.entity.ExamQuestionOptionEntity;
import com.examguard.modules.exams.entity.ExamVersionQuestionEntity;
import com.examguard.modules.exams.repository.ExamQuestionOptionRepository;
import com.examguard.modules.exams.repository.ExamVersionQuestionRepository;
import com.examguard.modules.questions.dto.QuestionDtos.AttachmentView;
import com.examguard.modules.questions.repository.QuestionAttachmentRepository;
import com.examguard.modules.scoring.dto.ScoringDtos.StudentAttemptReceipt;
import com.examguard.modules.scoring.service.ScoringService;
import com.examguard.modules.sessions.entity.ExamSessionEntity;
import com.examguard.modules.sessions.entity.ExamSessionPolicyVersionEntity;
import com.examguard.modules.sessions.entity.ExamSessionStudentEntity;
import com.examguard.modules.sessions.repository.ExamSessionPolicyVersionRepository;
import com.examguard.modules.sessions.repository.ExamSessionRepository;
import com.examguard.modules.sessions.repository.ExamSessionStudentRepository;
import com.examguard.modules.sessions.service.SessionAccessGuard;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.SecurityUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;

@Service
public class AttemptCommandService {

    private static final Logger log = LoggerFactory.getLogger(AttemptCommandService.class);

    public static final Set<String> ACTIVE_STATES = Set.of(
            "NOT_STARTED", "AUTHENTICATING", "READY", "IN_PROGRESS", "PAUSED", "INTERRUPTED", "RECONNECTING", "REQUIRES_REVIEW"
    );

    /** States in which the student has started and not yet finished the exam. */
    public static final Set<String> IN_EXAM_STATES = Set.of("IN_PROGRESS", "PAUSED", "INTERRUPTED", "RECONNECTING");

    /** In-exam states whose clock is running. */
    private static final Set<String> RUNNING_STATES = Set.of("IN_PROGRESS", "INTERRUPTED", "RECONNECTING");

    // Master Spec v2 §7 — Strict 13-state transition matrix
    private static final Map<String, Set<String>> ALLOWED_TRANSITIONS = Map.ofEntries(
            Map.entry("NOT_STARTED", Set.of("AUTHENTICATING", "EXPIRED")),
            Map.entry("AUTHENTICATING", Set.of("READY", "REQUIRES_REVIEW", "EXPIRED")),
            Map.entry("READY", Set.of("IN_PROGRESS", "EXPIRED", "VOIDED")),
            Map.entry("IN_PROGRESS", Set.of("PAUSED", "INTERRUPTED", "REQUIRES_REVIEW", "SUBMITTED", "AUTO_SUBMITTED", "RESET", "VOIDED")),
            Map.entry("PAUSED", Set.of("IN_PROGRESS", "AUTO_SUBMITTED", "RESET", "VOIDED")),
            Map.entry("INTERRUPTED", Set.of("RECONNECTING", "AUTO_SUBMITTED", "RESET", "VOIDED")),
            Map.entry("RECONNECTING", Set.of("IN_PROGRESS", "REQUIRES_REVIEW", "AUTO_SUBMITTED")),
            Map.entry("REQUIRES_REVIEW", Set.of("IN_PROGRESS", "READY", "RESET", "VOIDED", "AUTO_SUBMITTED")),
            Map.entry("SUBMITTED", Set.of("IN_PROGRESS", "VOIDED")),
            Map.entry("AUTO_SUBMITTED", Set.of("IN_PROGRESS", "VOIDED")),
            Map.entry("EXPIRED", Set.of()),
            Map.entry("VOIDED", Set.of()),
            Map.entry("RESET", Set.of())
    );

    private final ExamAttemptRepository attemptRepository;
    private final AttemptQuestionRepository attemptQuestionRepository;
    private final StudentAnswerRepository studentAnswerRepository;
    private final AnswerHistoryRepository answerHistoryRepository;
    private final AttemptSnapshotRepository snapshotRepository;
    private final AttemptDeviceSessionRepository deviceSessionRepository;
    private final ExamSessionRepository sessionRepository;
    private final ExamSessionStudentRepository sessionStudentRepository;
    private final ExamSessionPolicyVersionRepository sessionPolicyRepository;
    private final ExamVersionQuestionRepository evqRepository;
    private final ExamQuestionOptionRepository eqoRepository;
    private final QuestionAttachmentRepository attachmentRepository;
    private final SessionAccessGuard sessionAccessGuard;
    private final ScoringService scoringService;
    private final AuditService auditService;
    private final IncidentService incidentService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate txTemplate;

    public AttemptCommandService(
            ExamAttemptRepository attemptRepository,
            AttemptQuestionRepository attemptQuestionRepository,
            StudentAnswerRepository studentAnswerRepository,
            AnswerHistoryRepository answerHistoryRepository,
            AttemptSnapshotRepository snapshotRepository,
            AttemptDeviceSessionRepository deviceSessionRepository,
            ExamSessionRepository sessionRepository,
            ExamSessionStudentRepository sessionStudentRepository,
            ExamSessionPolicyVersionRepository sessionPolicyRepository,
            ExamVersionQuestionRepository evqRepository,
            ExamQuestionOptionRepository eqoRepository,
            QuestionAttachmentRepository attachmentRepository,
            SessionAccessGuard sessionAccessGuard,
            ScoringService scoringService,
            AuditService auditService,
            IncidentService incidentService,
            ObjectMapper objectMapper,
            PlatformTransactionManager txManager
    ) {
        this.attemptRepository = attemptRepository;
        this.attemptQuestionRepository = attemptQuestionRepository;
        this.studentAnswerRepository = studentAnswerRepository;
        this.answerHistoryRepository = answerHistoryRepository;
        this.snapshotRepository = snapshotRepository;
        this.deviceSessionRepository = deviceSessionRepository;
        this.sessionRepository = sessionRepository;
        this.sessionStudentRepository = sessionStudentRepository;
        this.sessionPolicyRepository = sessionPolicyRepository;
        this.evqRepository = evqRepository;
        this.eqoRepository = eqoRepository;
        this.attachmentRepository = attachmentRepository;
        this.sessionAccessGuard = sessionAccessGuard;
        this.scoringService = scoringService;
        this.auditService = auditService;
        this.incidentService = incidentService;
        this.objectMapper = objectMapper;
        this.txTemplate = new TransactionTemplate(txManager);
    }

    public static void assertValidTransition(String fromStatus, String toStatus) {
        Set<String> allowed = ALLOWED_TRANSITIONS.getOrDefault(fromStatus, Set.of());
        if (!allowed.contains(toStatus)) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION,
                    "Illegal ExamAttempt transition: " + fromStatus + " -> " + toStatus);
        }
    }

    // =========================================================================
    // 1. CHECK-IN / ENTER SESSION (Resumes existing active attempt — Principle #8)
    // =========================================================================

    @Transactional
    public AttemptStateResponse enterSession(UUID sessionId, EnterSessionRequest req, String clientIp) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        attemptRepository.lockEntry(sessionId, actor.userId());
        ExamSessionEntity session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam session not found"));

        ExamSessionStudentEntity enrollment = requireActiveEnrollment(sessionId, actor.userId());

        if (!Set.of("READY", "LIVE", "PAUSED").contains(session.getStatus())) {
            throw new AppException(ErrorCode.SESSION_NOT_OPEN, "Exam session is not open for check-in");
        }
        if (Instant.now().isBefore(session.getCheckinOpenAt())) {
            throw new AppException(ErrorCode.SESSION_CHECKIN_NOT_OPEN, "Check-in window has not opened yet");
        }

        List<ExamAttemptEntity> existingAttempts = attemptRepository
                .findBySessionIdAndStudentIdOrderByAttemptNoDesc(sessionId, actor.userId());

        // Never create a duplicate attempt if student already has an active attempt!
        Optional<ExamAttemptEntity> activeOpt = existingAttempts.stream()
                .filter(a -> ACTIVE_STATES.contains(a.getStatus()))
                .findFirst();

        Instant now = Instant.now();
        PolicyFlags policy = readPolicyFlags(session);
        boolean duplicateDevice = false;

        ExamAttemptEntity attempt;
        if (activeOpt.isPresent()) {
            attempt = activeOpt.get();
            if ("NOT_STARTED".equals(attempt.getStatus())) {
                transition(attempt, "AUTHENTICATING", now);
                attempt.setCheckedInAt(now);
                if (!policy.requireFaceVerification()) {
                    transition(attempt, "READY", now);
                }
                attemptRepository.save(attempt);
            }
            duplicateDevice = registerDeviceSession(attempt, actor.userId(), req, clientIp, now);
        } else {
            if (now.isAfter(session.getEndsAt())) {
                throw new AppException(ErrorCode.SESSION_NOT_OPEN, "Exam session time is over");
            }
            // A granted retake pays for exactly one attempt beyond the limit.
            if (CountedAttempts.used(existingAttempts) >= session.getMaxAttempts()
                    && sessionStudentRepository.consumeRetake(enrollment.getId()) == 0) {
                throw new AppException(ErrorCode.ATTEMPT_ALREADY_SUBMITTED, "No remaining exam attempts");
            }

            int nextAttemptNo = existingAttempts.isEmpty() ? 1 : existingAttempts.get(0).getAttemptNo() + 1;
            attempt = new ExamAttemptEntity();
            attempt.setId(UUID.randomUUID());
            attempt.setSessionId(sessionId);
            attempt.setExamVersionId(session.getExamVersionId());
            attempt.setStudentId(actor.userId());
            attempt.setAttemptNo(nextAttemptNo);
            attempt.setStatus("NOT_STARTED");
            attempt.setRiskScore(BigDecimal.ZERO);
            attempt.setCreatedAt(now);
            attempt.setUpdatedAt(now);

            // Walk strict state machine: NOT_STARTED -> AUTHENTICATING (-> READY when face verification not required)
            transition(attempt, "AUTHENTICATING", now);
            attempt.setCheckedInAt(now);
            if (!policy.requireFaceVerification()) {
                transition(attempt, "READY", now);
            }
            attemptRepository.save(attempt);
            duplicateDevice = registerDeviceSession(attempt, actor.userId(), req, clientIp, now);
        }

        return toAttemptStateResponse(attempt, session, policy, now, duplicateDevice);
    }

    /**
     * Device/readiness verification hook when face verification is NOT required by policy.
     * When requireFaceVerification is enabled, students MUST complete Face + Active Liveness
     * (or receive manual Proctor approval) — direct bypass is rejected with 403 FACE_VERIFICATION_REQUIRED.
     */
    @Transactional
    public AttemptStateResponse markReadyAfterVerification(UUID attemptId) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = findAttemptForOwner(attemptId, actor);
        ExamSessionEntity session = findSessionOrThrow(attempt.getSessionId());
        PolicyFlags policy = readPolicyFlags(session);
        Instant now = Instant.now();

        if ("AUTHENTICATING".equals(attempt.getStatus())) {
            if (policy.requireFaceVerification()) {
                throw new AppException(ErrorCode.FACE_VERIFICATION_REQUIRED,
                        "Face verification is required before transitioning to READY");
            }
            transition(attempt, "READY", now);
            attemptRepository.save(attempt);
        } else if ("REQUIRES_REVIEW".equals(attempt.getStatus())) {
            throw new AppException(ErrorCode.FACE_VERIFICATION_REQUIRED,
                    "Attempt requires manual proctor approval before starting");
        } else if (!"READY".equals(attempt.getStatus()) && !"IN_PROGRESS".equals(attempt.getStatus())) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION, "Attempt cannot transition to READY from " + attempt.getStatus());
        }
        return toAttemptStateResponse(attempt, session, policy, now, false);
    }

    /**
     * Internal hook called exclusively by FaceVerificationService upon VERIFIED decision.
     */
    @Transactional
    public String markReadyByFaceVerification(UUID attemptId) {
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        Instant now = Instant.now();
        if ("AUTHENTICATING".equals(attempt.getStatus()) || "REQUIRES_REVIEW".equals(attempt.getStatus())) {
            transition(attempt, "READY", now);
            attemptRepository.save(attempt);
            auditService.record("ATTEMPT_FACE_VERIFIED", "EXAM_ATTEMPT", attempt.getId().toString(), null,
                    Map.of("status", "AUTHENTICATING"),
                    Map.of("status", "READY"));
        }
        return attempt.getStatus();
    }

    /**
     * Internal hook called by FaceVerificationService on max retries exceeded or AI unavailability.
     */
    @Transactional
    public String markRequiresReviewFromAuth(UUID attemptId, String reason) {
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        Instant now = Instant.now();
        String prev = attempt.getStatus();
        if ("AUTHENTICATING".equals(prev)) {
            transition(attempt, "REQUIRES_REVIEW", now);
            attemptRepository.save(attempt);
            auditService.record("ATTEMPT_CHECKIN_MANUAL_REVIEW", "EXAM_ATTEMPT", attempt.getId().toString(), reason,
                    Map.of("status", prev),
                    Map.of("status", "REQUIRES_REVIEW"));
        }
        return attempt.getStatus();
    }

    /**
     * Proctor / Teacher manual approval when face verification fell back to MANUAL_REVIEW or SERVICE_UNAVAILABLE.
     */
    @Transactional
    public AttemptStateResponse approveCheckInManually(UUID attemptId, String reason) {
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        sessionAccessGuard.enforceView(SecurityUtils.requirePrincipal(), attempt.getSessionId());
        ExamSessionEntity session = findSessionOrThrow(attempt.getSessionId());
        Instant now = Instant.now();
        String prev = attempt.getStatus();
        if (!"REQUIRES_REVIEW".equals(prev) && !"AUTHENTICATING".equals(prev)) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION,
                    "Attempt cannot be manually approved from state " + prev);
        }
        transition(attempt, "READY", now);
        attemptRepository.save(attempt);
        auditService.record("ATTEMPT_CHECKIN_MANUAL_APPROVE", "EXAM_ATTEMPT", attempt.getId().toString(), reason.trim(),
                Map.of("status", prev),
                Map.of("status", "READY"));
        return toAttemptStateResponse(attempt, session, readPolicyFlags(session), now, false);
    }

    // =========================================================================
    // 2. START ATTEMPT (Server-authoritative timer + frozen attempt_questions)
    // =========================================================================

    @Transactional
    public AttemptWorkspaceResponse startAttempt(UUID attemptId, EnterSessionRequest req, String clientIp) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        enforceOwner(attempt, actor);
        enforceSessionAccess(attempt);

        if (!sessionRepository.tryShareStatus(attempt.getSessionId().toString())) {
            throw new AppException(ErrorCode.SESSION_NOT_OPEN, "Exam session status is being changed");
        }
        ExamSessionEntity session = findSessionOrThrow(attempt.getSessionId());
        if (!"LIVE".equals(session.getStatus())) {
            throw new AppException(ErrorCode.SESSION_NOT_OPEN, "Exam session is not live");
        }

        Instant now = Instant.now();
        if (now.isAfter(session.getEndsAt())) {
            throw new AppException(ErrorCode.SESSION_NOT_OPEN, "Exam session has ended");
        }

        boolean duplicateDevice = false;
        if ("READY".equals(attempt.getStatus())) {
            if (now.isBefore(session.getStartsAt())) {
                throw new AppException(ErrorCode.SESSION_NOT_STARTED, "Exam session start time has not been reached");
            }
            ExamSessionStudentEntity enrollment = requireActiveEnrollment(session.getId(), actor.userId());

            Instant computedDeadline = now.plusSeconds(session.getDurationMinutes() * 60L);
            Instant effectiveDeadline = computedDeadline.isBefore(session.getEndsAt()) ? computedDeadline : session.getEndsAt();

            transition(attempt, "IN_PROGRESS", now);
            attempt.setStartedAt(now);
            attempt.setDeadlineAt(effectiveDeadline);
            attempt.setLastHeartbeatAt(now);
            attemptRepository.save(attempt);

            materializeAttemptQuestions(attempt, enrollment.getAssignedVariantCode());
            duplicateDevice = registerDeviceSession(attempt, actor.userId(), req, clientIp, now);

            auditService.record("ATTEMPT_START", "EXAM_ATTEMPT", attempt.getId().toString(), null, null, Map.of(
                    "sessionId", session.getId().toString(),
                    "variantCode", enrollment.getAssignedVariantCode(),
                    "deadlineAt", effectiveDeadline.toString()
            ));
        } else if ("IN_PROGRESS".equals(attempt.getStatus())) {
            // Idempotent start: return existing workspace without resetting timer
            duplicateDevice = registerDeviceSession(attempt, actor.userId(), req, clientIp, now);
        } else if ("INTERRUPTED".equals(attempt.getStatus()) || "RECONNECTING".equals(attempt.getStatus())) {
            return reconnectAttempt(attemptId, req, clientIp);
        } else if ("AUTHENTICATING".equals(attempt.getStatus()) || "REQUIRES_REVIEW".equals(attempt.getStatus())) {
            throw new AppException(ErrorCode.FACE_VERIFICATION_REQUIRED,
                    "Student must complete face verification or proctor approval before starting attempt");
        } else {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION, "Cannot start attempt from state " + attempt.getStatus());
        }

        return buildWorkspaceResponse(attempt, session, now, duplicateDevice);
    }

    // =========================================================================
    // 3. WORKSPACE FETCH (Student-safe DTOs: zero isCorrect / explanation)
    // =========================================================================

    @Transactional(readOnly = true)
    public AttemptWorkspaceResponse getWorkspace(UUID attemptId) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = findAttemptForOwner(attemptId, actor);
        enforceSessionAccess(attempt);
        ExamSessionEntity session = findSessionOrThrow(attempt.getSessionId());
        return buildWorkspaceResponse(attempt, session, Instant.now(), false);
    }

    // =========================================================================
    // 4. SERVER-AUTHORITATIVE HEARTBEAT
    // =========================================================================

    @Transactional
    public HeartbeatResponse heartbeat(UUID attemptId) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        enforceOwner(attempt, actor);
        enforceSessionAccess(attempt);

        ExamSessionEntity session = findSessionOrThrow(attempt.getSessionId());
        Instant now = Instant.now();
        attempt.setLastHeartbeatAt(now);

        if ("IN_PROGRESS".equals(attempt.getStatus()) && isPastGraceDeadline(attempt, session, now)) {
            executeAutoSubmitLocked(attempt, session, now, "AUTO_TIMEOUT", null);
        } else {
            attemptRepository.save(attempt);
        }

        return new HeartbeatResponse(
                attempt.getId(),
                attempt.getStatus(),
                now,
                attempt.getDeadlineAt(),
                computeRemainingSeconds(attempt, now),
                attempt.getReverifyRequestedAt(),
                attempt.getReverifyReason()
        );
    }

    // =========================================================================
    // 5. AUTOSAVE (Idempotent by Idempotency-Key + Version Conflict Guard)
    // =========================================================================

    @Transactional
    public SaveAnswerResponse saveAnswer(UUID attemptId, SaveAnswerRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = lockAttemptForOwner(attemptId, actor);
        enforceSessionAccess(attempt);
        ExamSessionEntity session = findSessionOrThrow(attempt.getSessionId());
        return processSingleAnswerSave(attempt, session, req, Instant.now());
    }

    @Transactional
    public SyncAnswersResponse syncPendingAnswers(UUID attemptId, SyncAnswersRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = lockAttemptForOwner(attemptId, actor);
        enforceSessionAccess(attempt);
        ExamSessionEntity session = findSessionOrThrow(attempt.getSessionId());
        Instant now = Instant.now();

        // Sort operations by clientSequence ascending when provided
        List<SaveAnswerRequest> ordered = new ArrayList<>(req.operations());
        ordered.sort(Comparator.comparing(op -> op.clientSequence() != null ? op.clientSequence() : Long.MAX_VALUE));

        List<SyncOperationOutcome> outcomes = new ArrayList<>();
        for (SaveAnswerRequest op : ordered) {
            try {
                SaveAnswerResponse saved = processSingleAnswerSave(attempt, session, op, now);
                outcomes.add(new SyncOperationOutcome(
                        op.idempotencyKey(),
                        op.examVersionQuestionId(),
                        saved.deduplicated() ? "DEDUPLICATED" : "SAVED",
                        saved.answerVersion(),
                        saved.savedAt()
                ));
            } catch (AppException ex) {
                if (ex.getErrorCode() == ErrorCode.ANSWER_SYNC_CONFLICT) {
                    StudentAnswerEntity current = studentAnswerRepository
                            .findByAttemptIdAndExamVersionQuestionId(attempt.getId(), op.examVersionQuestionId())
                            .orElse(null);
                    outcomes.add(new SyncOperationOutcome(
                            op.idempotencyKey(),
                            op.examVersionQuestionId(),
                            "CONFLICT",
                            current != null ? current.getAnswerVersion() : 0L,
                            current != null ? current.getSavedAt() : now
                    ));
                    incidentService.openSystemIncident(
                            attempt.getSessionId(), attempt.getId(), attempt.getStudentId(),
                            "ANSWER_SYNC_CONFLICT", "MEDIUM",
                            "Xung đột đồng bộ đáp án khi kết nối lại",
                            "Đáp án trên máy thí sinh cũ hơn bản đã lưu trên máy chủ. Hệ thống giữ bản trên máy chủ.",
                            actor.userId()
                    );
                } else {
                    throw ex;
                }
            }
        }

        return new SyncAnswersResponse(now, computeRemainingSeconds(attempt, now), attempt.getStatus(), outcomes);
    }

    @Transactional
    public void markQuestionForReview(UUID attemptId, UUID examVersionQuestionId, boolean marked) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = findAttemptForOwner(attemptId, actor);
        enforceSessionAccess(attempt);
        ensureEditable(attempt, findSessionOrThrow(attempt.getSessionId()), Instant.now());

        AttemptQuestionEntity aq = attemptQuestionRepository
                .findByAttemptIdAndExamVersionQuestionId(attemptId, examVersionQuestionId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt question not found"));
        aq.setMarkedForReview(marked);
        attemptQuestionRepository.save(aq);
    }

    // =========================================================================
    // 6. RECONNECT & INTERRUPT (Network / Session Recovery)
    // =========================================================================

    @Transactional
    public void markInterrupted(UUID attemptId) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        enforceOwner(attempt, actor);
        if ("IN_PROGRESS".equals(attempt.getStatus())) {
            transition(attempt, "INTERRUPTED", Instant.now());
            attemptRepository.save(attempt);
        }
    }

    @Transactional
    public AttemptWorkspaceResponse reconnectAttempt(UUID attemptId, EnterSessionRequest req, String clientIp) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        enforceOwner(attempt, actor);

        // Coming back depends on whether the session is paused, so not while that is being decided.
        if (Set.of("INTERRUPTED", "RECONNECTING").contains(attempt.getStatus())
                && !sessionRepository.tryShareStatus(attempt.getSessionId().toString())) {
            throw new AppException(ErrorCode.CONFLICT_CONCURRENT_UPDATE, "Exam session status is being changed");
        }
        ExamSessionEntity session = findSessionOrThrow(attempt.getSessionId());
        Instant now = Instant.now();

        if ("VOIDED".equals(attempt.getStatus())) {
            throw new AppException(ErrorCode.ATTEMPT_VOIDED, "Attempt has been voided");
        }
        if ("SUBMITTED".equals(attempt.getStatus()) || "AUTO_SUBMITTED".equals(attempt.getStatus())) {
            throw new AppException(ErrorCode.ATTEMPT_ALREADY_SUBMITTED, "Attempt already submitted");
        }
        if (!"RESET".equals(attempt.getStatus()) && isPastGraceDeadline(attempt, session, now)) {
            executeAutoSubmitLocked(attempt, session, now, "AUTO_TIMEOUT", null);
            throw new AppException(ErrorCode.ATTEMPT_TIME_EXPIRED, "Attempt deadline expired");
        }
        enforceSessionAccess(attempt);

        if ("INTERRUPTED".equals(attempt.getStatus())) {
            transition(attempt, "RECONNECTING", now);
        }
        if ("RECONNECTING".equals(attempt.getStatus())) {
            transition(attempt, "IN_PROGRESS", now);
            if ("PAUSED".equals(session.getStatus())) {
                // They were offline when the session was paused. Someone still working was let continue by staff.
                transition(attempt, "PAUSED", now);
                attempt.setPausedAt(now);
                attempt.setPausedWithSession(true);
            }
        }

        attempt.setLastHeartbeatAt(now);
        attemptRepository.save(attempt);
        boolean duplicateDevice = registerDeviceSession(attempt, actor.userId(), req, clientIp, now);

        return buildWorkspaceResponse(attempt, session, now, duplicateDevice);
    }

    // =========================================================================
    // 7. IDEMPOTENT SUBMIT & AUTO-SUBMIT
    // =========================================================================

    @Transactional
    public StudentAttemptReceipt submitAttempt(UUID attemptId) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        enforceOwner(attempt, actor);

        // Idempotent double-submit: return existing receipt cleanly!
        if ("SUBMITTED".equals(attempt.getStatus()) || "AUTO_SUBMITTED".equals(attempt.getStatus())) {
            return scoringService.getAttemptReceipt(attemptId);
        }
        enforceSessionAccess(attempt);
        if ("VOIDED".equals(attempt.getStatus())) {
            throw new AppException(ErrorCode.ATTEMPT_VOIDED, "Attempt has been voided");
        }
        if ("PAUSED".equals(attempt.getStatus())) {
            throw new AppException(ErrorCode.ATTEMPT_PAUSED, "Attempt is currently paused");
        }

        Instant now = Instant.now();
        transition(attempt, "SUBMITTED", now);
        attempt.setSubmittedAt(now);
        attempt.setSubmissionType("MANUAL");
        attemptRepository.save(attempt);

        deactivateDeviceSessions(attempt.getId(), now);
        createSnapshot(attempt, "SUBMIT", actor.userId(), now);
        scoringService.scoreAttempt(attempt);

        auditService.record("ATTEMPT_SUBMIT", "EXAM_ATTEMPT", attempt.getId().toString(), null,
                Map.of("status", "IN_PROGRESS"),
                Map.of("status", "SUBMITTED", "submissionType", "MANUAL"));

        return scoringService.getAttemptReceipt(attemptId);
    }

    /**
     * Called by AutoSubmitScheduler. Every attempt is submitted in its own transaction, so one that
     * fails is retried on the next run without holding back the others.
     */
    public int processExpiredAttempts() {
        int count = 0;
        for (UUID attemptId : attemptRepository.findExpiredIdsForAutoSubmit(Instant.now())) {
            try {
                if (Boolean.TRUE.equals(txTemplate.execute(tx -> autoSubmitIfExpired(attemptId)))) {
                    count++;
                }
            } catch (RuntimeException ex) {
                log.error("Auto-submit failed [attemptId={}]: {}", attemptId, ex.getMessage());
            }
        }
        return count;
    }

    private boolean autoSubmitIfExpired(UUID attemptId) {
        Instant now = Instant.now();
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId).orElse(null);
        // Submitted, paused or extended while we were waiting for the row.
        if (attempt == null || !RUNNING_STATES.contains(attempt.getStatus())) {
            return false;
        }
        ExamSessionEntity session = findSessionOrThrow(attempt.getSessionId());
        if (!isPastGraceDeadline(attempt, session, now)) {
            return false;
        }
        executeAutoSubmitLocked(attempt, session, now, "AUTO_TIMEOUT", null);
        return true;
    }

    @Transactional
    public void autoSubmitForSessionClose(ExamSessionEntity session, UUID actorId) {
        Instant now = Instant.now();
        // Not started first: whoever starts just before their row is reached is then collected with the running ones.
        forEachLocked(session.getId(), Set.of("NOT_STARTED", "AUTHENTICATING", "READY"), att -> {
            transition(att, "EXPIRED", now);
            attemptRepository.save(att);
        });
        forEachLocked(session.getId(), Set.of("IN_PROGRESS", "PAUSED", "INTERRUPTED", "RECONNECTING"),
                att -> executeAutoSubmitLocked(att, session, now, "AUTO_TIMEOUT", actorId));
    }

    /** Locks the attempts in a fixed order and skips those that left the given states while we waited. */
    private void forEachLocked(UUID sessionId, Set<String> states, Consumer<ExamAttemptEntity> action) {
        for (UUID id : attemptRepository.findIdsBySessionIdAndStatusIn(sessionId, states)) {
            attemptRepository.findByIdForUpdate(id)
                    .filter(att -> states.contains(att.getStatus()))
                    .ifPresent(action);
        }
    }

    @Transactional
    public void pauseAllRunningForSession(UUID sessionId) {
        Instant now = Instant.now();
        forEachLocked(sessionId, Set.of("IN_PROGRESS"), att -> {
            transition(att, "PAUSED", now);
            att.setPausedAt(now);
            att.setPausedWithSession(true);
            attemptRepository.save(att);
        });
    }

    @Transactional
    public void resumeAllPausedForSession(UUID sessionId) {
        Instant now = Instant.now();
        forEachLocked(sessionId, Set.of("PAUSED"), att -> {
            if (!att.isPausedWithSession()) {
                return; // Paused on their own: only a resume of that student ends it.
            }
            int pauseSecs = att.getPausedAt() != null
                    ? (int) Math.max(0, Duration.between(att.getPausedAt(), now).getSeconds())
                    : 0;
            transition(att, "IN_PROGRESS", now);
            att.setAccumulatedPauseSeconds(att.getAccumulatedPauseSeconds() + pauseSecs);
            if (att.getDeadlineAt() != null) {
                att.setDeadlineAt(att.getDeadlineAt().plusSeconds(pauseSecs));
            }
            att.setPausedAt(null);
            att.setPausedWithSession(false);
            attemptRepository.save(att);
        });
    }

    // =========================================================================
    // INTERNAL HELPERS
    // =========================================================================

    private SaveAnswerResponse processSingleAnswerSave(
            ExamAttemptEntity attempt,
            ExamSessionEntity session,
            SaveAnswerRequest req,
            Instant now
    ) {
        // 1. Idempotency check BEFORE mutating anything
        Optional<AnswerHistoryEntity> existingHist = answerHistoryRepository.findByIdempotencyKey(req.idempotencyKey().trim());
        if (existingHist.isPresent()) {
            AnswerHistoryEntity h = existingHist.get();
            return new SaveAnswerResponse(
                    h.getExamVersionQuestionId(),
                    parseUuidList(h.getSelectedOptionIdsJson()),
                    h.getAnswerVersion(),
                    h.getRecordedAt(),
                    true,
                    now
            );
        }

        // 2. Verify attempt is editable & within server deadline + grace period
        ensureEditable(attempt, session, now);

        // 3. Verify question belongs to this attempt & all selected option UUIDs belong to that question
        attemptQuestionRepository.findByAttemptIdAndExamVersionQuestionId(attempt.getId(), req.examVersionQuestionId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Question does not belong to this attempt"));

        List<UUID> validOptionIds = eqoRepository
                .findByExamVersionQuestionIdOrderByDisplayOrderAsc(req.examVersionQuestionId())
                .stream()
                .map(ExamQuestionOptionEntity::getId)
                .toList();
        Set<UUID> validOptionSet = new HashSet<>(validOptionIds);
        List<UUID> distinctSelected = req.selectedOptionIds().stream().distinct().toList();
        for (UUID optId : distinctSelected) {
            if (!validOptionSet.contains(optId)) {
                throw new AppException(ErrorCode.VALIDATION_FAILED, "Selected option does not belong to this question");
            }
        }

        // 4. Upsert student_answers with optimistic version conflict guard
        Optional<StudentAnswerEntity> existingOpt = studentAnswerRepository
                .findByAttemptIdAndExamVersionQuestionId(attempt.getId(), req.examVersionQuestionId());

        long nextVersion;
        StudentAnswerEntity answer;
        if (existingOpt.isPresent()) {
            answer = existingOpt.get();
            if (req.expectedAnswerVersion() != null && req.expectedAnswerVersion() < answer.getAnswerVersion()) {
                throw new AppException(ErrorCode.ANSWER_SYNC_CONFLICT, "Answer version conflict detected");
            }
            nextVersion = answer.getAnswerVersion() + 1;
        } else {
            answer = new StudentAnswerEntity();
            answer.setId(UUID.randomUUID());
            answer.setAttemptId(attempt.getId());
            answer.setExamVersionQuestionId(req.examVersionQuestionId());
            nextVersion = 1L;
        }

        String jsonSelected = writeJson(distinctSelected);
        answer.setSelectedOptionIdsJson(jsonSelected);
        answer.setAnswerVersion(nextVersion);
        answer.setLastIdempotencyKey(req.idempotencyKey().trim());
        answer.setSavedAt(now);
        studentAnswerRepository.save(answer);

        // 5. Append-only answer_history
        AnswerHistoryEntity hist = new AnswerHistoryEntity();
        hist.setId(UUID.randomUUID());
        hist.setAttemptId(attempt.getId());
        hist.setExamVersionQuestionId(req.examVersionQuestionId());
        hist.setSelectedOptionIdsJson(jsonSelected);
        hist.setAnswerVersion(nextVersion);
        hist.setIdempotencyKey(req.idempotencyKey().trim());
        hist.setClientSequence(req.clientSequence());
        hist.setRecordedAt(now);
        answerHistoryRepository.save(hist);

        attempt.setLastHeartbeatAt(now);
        attemptRepository.save(attempt);

        return new SaveAnswerResponse(
                req.examVersionQuestionId(),
                distinctSelected,
                nextVersion,
                now,
                false,
                now
        );
    }

    private void executeAutoSubmitLocked(ExamAttemptEntity attempt, ExamSessionEntity session, Instant now, String subType, UUID actorId) {
        if ("SUBMITTED".equals(attempt.getStatus()) || "AUTO_SUBMITTED".equals(attempt.getStatus())) {
            return;
        }
        transition(attempt, "AUTO_SUBMITTED", now);
        attempt.setSubmittedAt(now);
        attempt.setSubmissionType(subType);
        attemptRepository.save(attempt);

        deactivateDeviceSessions(attempt.getId(), now);
        createSnapshot(attempt, "AUTO_SUBMIT", actorId, now);
        scoringService.scoreAttempt(attempt);
        log.info("Auto-submitted attemptId={} sessionId={} submissionType={}", attempt.getId(), session.getId(), subType);
    }

    private void ensureEditable(ExamAttemptEntity attempt, ExamSessionEntity session, Instant now) {
        if ("SUBMITTED".equals(attempt.getStatus()) || "AUTO_SUBMITTED".equals(attempt.getStatus())) {
            throw new AppException(ErrorCode.ATTEMPT_ALREADY_SUBMITTED, "Attempt already submitted");
        }
        if ("PAUSED".equals(attempt.getStatus())) {
            throw new AppException(ErrorCode.ATTEMPT_PAUSED, "Attempt is paused");
        }
        if ("VOIDED".equals(attempt.getStatus())) {
            throw new AppException(ErrorCode.ATTEMPT_VOIDED, "Attempt is voided");
        }
        if (!"IN_PROGRESS".equals(attempt.getStatus())) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION, "Attempt is not in progress: " + attempt.getStatus());
        }
        if (isPastGraceDeadline(attempt, session, now)) {
            throw new AppException(ErrorCode.ATTEMPT_TIME_EXPIRED, "Server deadline exceeded");
        }
    }

    private boolean isPastGraceDeadline(ExamAttemptEntity attempt, ExamSessionEntity session, Instant now) {
        if (attempt.getDeadlineAt() == null) return false;
        // The clock stands still while paused; the deadline itself is only moved on resume.
        Instant clock = "PAUSED".equals(attempt.getStatus()) && attempt.getPausedAt() != null ? attempt.getPausedAt() : now;
        return clock.isAfter(attempt.getDeadlineAt().plusSeconds(session.getGracePeriodSeconds()));
    }

    private long computeRemainingSeconds(ExamAttemptEntity attempt, Instant now) {
        if (attempt.getDeadlineAt() == null) return 0L;
        if ("PAUSED".equals(attempt.getStatus()) && attempt.getPausedAt() != null) {
            return Math.max(0L, Duration.between(attempt.getPausedAt(), attempt.getDeadlineAt()).getSeconds());
        }
        if ("SUBMITTED".equals(attempt.getStatus()) || "AUTO_SUBMITTED".equals(attempt.getStatus()) || "EXPIRED".equals(attempt.getStatus())) {
            return 0L;
        }
        return Math.max(0L, Duration.between(now, attempt.getDeadlineAt()).getSeconds());
    }

    private void materializeAttemptQuestions(ExamAttemptEntity attempt, String variantCode) {
        if (!attemptQuestionRepository.findByAttemptIdOrderByDisplayOrderAsc(attempt.getId()).isEmpty()) {
            return;
        }
        List<ExamVersionQuestionEntity> variantQs = evqRepository
                .findByExamVersionIdAndVariantCodeOrderByDisplayOrderAsc(attempt.getExamVersionId(), variantCode);
        if (variantQs.isEmpty()) {
            variantQs = evqRepository.findByExamVersionIdAndVariantCodeOrderByDisplayOrderAsc(attempt.getExamVersionId(), "M01");
        }
        List<UUID> evqIds = variantQs.stream().map(ExamVersionQuestionEntity::getId).toList();
        Map<UUID, List<ExamQuestionOptionEntity>> optsByEvq = new HashMap<>();
        if (!evqIds.isEmpty()) {
            for (ExamQuestionOptionEntity opt : eqoRepository.findByExamVersionQuestionIdInOrderByDisplayOrderAsc(evqIds)) {
                optsByEvq.computeIfAbsent(opt.getExamVersionQuestionId(), k -> new ArrayList<>()).add(opt);
            }
        }
        List<AttemptQuestionEntity> batch = new ArrayList<>();
        for (ExamVersionQuestionEntity q : variantQs) {
            List<UUID> optOrder = optsByEvq.getOrDefault(q.getId(), List.of()).stream()
                    .map(ExamQuestionOptionEntity::getId)
                    .toList();
            AttemptQuestionEntity aq = new AttemptQuestionEntity();
            aq.setId(UUID.randomUUID());
            aq.setAttemptId(attempt.getId());
            aq.setExamVersionQuestionId(q.getId());
            aq.setDisplayOrder(q.getDisplayOrder());
            aq.setOptionOrderJson(writeJson(optOrder));
            aq.setMarkedForReview(false);
            batch.add(aq);
        }
        attemptQuestionRepository.saveAll(batch);
    }

    private boolean registerDeviceSession(
            ExamAttemptEntity attempt,
            UUID userId,
            EnterSessionRequest req,
            String clientIp,
            Instant now
    ) {
        String fp = (req != null && req.deviceFingerprint() != null && !req.deviceFingerprint().isBlank())
                ? req.deviceFingerprint().trim()
                : "web-default";
        List<AttemptDeviceSessionEntity> actives = deviceSessionRepository.findByAttemptIdAndActiveTrue(attempt.getId());
        boolean duplicate = false;
        for (AttemptDeviceSessionEntity active : actives) {
            if (!active.getDeviceFingerprint().equals(fp)) {
                duplicate = true;
            }
            active.setActive(false);
            active.setDisconnectedAt(now);
            deviceSessionRepository.save(active);
        }
        AttemptDeviceSessionEntity ds = new AttemptDeviceSessionEntity();
        ds.setId(UUID.randomUUID());
        ds.setAttemptId(attempt.getId());
        ds.setUserId(userId);
        ds.setDeviceFingerprint(fp);
        ds.setBrowserFamily(req != null ? req.browserFamily() : null);
        ds.setBrowserVersion(req != null ? req.browserVersion() : null);
        ds.setIpAddress(clientIp);
        ds.setActive(true);
        ds.setConnectedAt(now);
        deviceSessionRepository.save(ds);
        if (duplicate) {
            incidentService.openSystemIncident(
                    attempt.getSessionId(), attempt.getId(), userId,
                    "DUPLICATE_DEVICE_SESSION", "HIGH",
                    "Phát hiện đăng nhập bài thi trên thiết bị khác",
                    "Thí sinh mở cùng lượt thi trên một thiết bị khác; thiết bị trước đó đã tự ngắt.",
                    userId
            );
        }
        return duplicate;
    }

    private void deactivateDeviceSessions(UUID attemptId, Instant now) {
        for (AttemptDeviceSessionEntity ds : deviceSessionRepository.findByAttemptIdAndActiveTrue(attemptId)) {
            ds.setActive(false);
            ds.setDisconnectedAt(now);
            deviceSessionRepository.save(ds);
        }
    }

    private void createSnapshot(ExamAttemptEntity attempt, String type, UUID actorId, Instant now) {
        List<StudentAnswerEntity> answers = studentAnswerRepository.findByAttemptId(attempt.getId());
        Map<String, Object> answerMap = new LinkedHashMap<>();
        for (StudentAnswerEntity a : answers) {
            answerMap.put(a.getExamVersionQuestionId().toString(), Map.of(
                    "selectedOptionIds", parseUuidList(a.getSelectedOptionIdsJson()),
                    "answerVersion", a.getAnswerVersion(),
                    "savedAt", a.getSavedAt().toString()
            ));
        }
        Map<String, Object> timerMap = new LinkedHashMap<>();
        timerMap.put("startedAt", attempt.getStartedAt() != null ? attempt.getStartedAt().toString() : null);
        timerMap.put("deadlineAt", attempt.getDeadlineAt() != null ? attempt.getDeadlineAt().toString() : null);
        timerMap.put("accumulatedPauseSeconds", attempt.getAccumulatedPauseSeconds());
        timerMap.put("extendedSeconds", attempt.getExtendedSeconds());
        timerMap.put("capturedAt", now.toString());

        AttemptSnapshotEntity snap = new AttemptSnapshotEntity();
        snap.setId(UUID.randomUUID());
        snap.setAttemptId(attempt.getId());
        snap.setSnapshotType(type);
        snap.setAnswersSnapshotJson(writeJson(answerMap));
        snap.setTimerSnapshotJson(writeJson(timerMap));
        snap.setCreatedBy(actorId);
        snap.setCreatedAt(now);
        snapshotRepository.save(snap);
    }

    private AttemptWorkspaceResponse buildWorkspaceResponse(
            ExamAttemptEntity attempt,
            ExamSessionEntity session,
            Instant now,
            boolean duplicateDevice
    ) {
        PolicyFlags policy = readPolicyFlags(session);
        AttemptStateResponse state = toAttemptStateResponse(attempt, session, policy, now, duplicateDevice);

        List<AttemptQuestionEntity> aqs = attemptQuestionRepository.findByAttemptIdOrderByDisplayOrderAsc(attempt.getId());
        List<UUID> evqIds = aqs.stream().map(AttemptQuestionEntity::getExamVersionQuestionId).toList();

        Map<UUID, ExamVersionQuestionEntity> evqMap = new HashMap<>();
        for (ExamVersionQuestionEntity q : evqRepository.findAllById(evqIds)) {
            evqMap.put(q.getId(), q);
        }

        Map<UUID, Map<UUID, ExamQuestionOptionEntity>> optionsByEvqAndId = new HashMap<>();
        if (!evqIds.isEmpty()) {
            for (ExamQuestionOptionEntity opt : eqoRepository.findByExamVersionQuestionIdInOrderByDisplayOrderAsc(evqIds)) {
                optionsByEvqAndId.computeIfAbsent(opt.getExamVersionQuestionId(), k -> new LinkedHashMap<>())
                        .put(opt.getId(), opt);
            }
        }

        List<WorkspaceQuestion> workspaceQuestions = new ArrayList<>();
        for (AttemptQuestionEntity aq : aqs) {
            ExamVersionQuestionEntity evq = evqMap.get(aq.getExamVersionQuestionId());
            if (evq == null) continue;
            List<UUID> optOrder = parseUuidList(aq.getOptionOrderJson());
            Map<UUID, ExamQuestionOptionEntity> optLookup = optionsByEvqAndId.getOrDefault(evq.getId(), Map.of());

            List<WorkspaceOption> safeOptions = new ArrayList<>();
            int idx = 1;
            for (UUID optId : optOrder) {
                ExamQuestionOptionEntity opt = optLookup.get(optId);
                if (opt != null) {
                    // Strictly omit isCorrect!
                    safeOptions.add(new WorkspaceOption(opt.getId(), opt.getLabelSnapshot(), idx++));
                }
            }

            List<AttachmentView> attachments = attachmentRepository
                    .findByQuestionVersionIdOrderByCreatedAtAsc(evq.getSourceQuestionVersionId())
                    .stream()
                    .map(a -> new AttachmentView(a.getId(), a.getFileName(), a.getMimeType(), a.getSizeBytes(), a.getCreatedAt()))
                    .toList();

            workspaceQuestions.add(new WorkspaceQuestion(
                    evq.getId(),
                    aq.getDisplayOrder(),
                    evq.getContentSnapshot(),
                    evq.getQuestionType(),
                    evq.getPoints(),
                    aq.isMarkedForReview(),
                    safeOptions,
                    attachments
            ));
        }

        Map<UUID, SavedAnswerView> savedMap = new LinkedHashMap<>();
        for (StudentAnswerEntity ans : studentAnswerRepository.findByAttemptId(attempt.getId())) {
            savedMap.put(ans.getExamVersionQuestionId(), new SavedAnswerView(
                    ans.getExamVersionQuestionId(),
                    parseUuidList(ans.getSelectedOptionIdsJson()),
                    ans.getAnswerVersion(),
                    ans.getSavedAt()
            ));
        }

        return new AttemptWorkspaceResponse(state, workspaceQuestions, savedMap);
    }

    private AttemptStateResponse toAttemptStateResponse(
            ExamAttemptEntity attempt,
            ExamSessionEntity session,
            PolicyFlags policy,
            Instant now,
            boolean duplicateDevice
    ) {
        return new AttemptStateResponse(
                attempt.getId(),
                session.getId(),
                session.getCode(),
                session.getTitle(),
                attempt.getAttemptNo(),
                attempt.getStatus(),
                policy.requireFaceVerification(),
                policy.allowBackNavigation(),
                policy.allowReviewBeforeSubmit(),
                policy.enableBrowserMonitoring(),
                policy.requireFullscreen(),
                policy.enableContinuousAi(),
                policy.aiCheckIntervalSeconds(),
                now,
                attempt.getStartedAt(),
                attempt.getDeadlineAt(),
                computeRemainingSeconds(attempt, now),
                duplicateDevice,
                session.getStartsAt(),
                attempt.getReverifyRequestedAt(),
                attempt.getReverifyReason()
        );
    }

    private void transition(ExamAttemptEntity attempt, String targetStatus, Instant now) {
        assertValidTransition(attempt.getStatus(), targetStatus);
        attempt.setStatus(targetStatus);
        attempt.setUpdatedAt(now);
    }

    private ExamAttemptEntity findAttemptForOwner(UUID attemptId, ExamGuardPrincipal actor) {
        ExamAttemptEntity attempt = attemptRepository.findById(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        enforceOwner(attempt, actor);
        return attempt;
    }

    /** Answers and submission take turns on the attempt, so nothing is reported as saved after the paper was graded. */
    private ExamAttemptEntity lockAttemptForOwner(UUID attemptId, ExamGuardPrincipal actor) {
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        enforceOwner(attempt, actor);
        return attempt;
    }

    private void enforceOwner(ExamAttemptEntity attempt, ExamGuardPrincipal actor) {
        if (!attempt.getStudentId().equals(actor.userId())) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "Cannot access another student's exam attempt");
        }
    }

    /**
     * A removed or locked student must not keep working on an unfinished attempt.
     * Finished attempts stay reachable so the student can still open the receipt.
     */
    private void enforceSessionAccess(ExamAttemptEntity attempt) {
        if (ACTIVE_STATES.contains(attempt.getStatus())) {
            requireActiveEnrollment(attempt.getSessionId(), attempt.getStudentId());
        }
    }

    private ExamSessionStudentEntity requireActiveEnrollment(UUID sessionId, UUID studentId) {
        ExamSessionStudentEntity enrollment = sessionStudentRepository.findBySessionIdAndStudentId(sessionId, studentId)
                .filter(e -> !"REMOVED".equals(e.getAccessStatus()))
                .orElseThrow(() -> new AppException(ErrorCode.STUDENT_NOT_IN_SESSION, "Student is not enrolled in this session"));
        if ("LOCKED".equals(enrollment.getAccessStatus())) {
            throw new AppException(ErrorCode.SESSION_ACCESS_LOCKED, "Student access to this session is locked");
        }
        return enrollment;
    }

    private ExamSessionEntity findSessionOrThrow(UUID sessionId) {
        return sessionRepository.findById(sessionId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam session not found"));
    }

    private record PolicyFlags(
            boolean requireFaceVerification,
            boolean allowBackNavigation,
            boolean allowReviewBeforeSubmit,
            boolean enableBrowserMonitoring,
            boolean requireFullscreen,
            boolean enableContinuousAi,
            int aiCheckIntervalSeconds
    ) {}

    private PolicyFlags readPolicyFlags(ExamSessionEntity session) {
        Optional<ExamSessionPolicyVersionEntity> pv = sessionPolicyRepository
                .findBySessionIdAndVersionNo(session.getId(), session.getActivePolicyVersionNo());
        if (pv.isPresent()) {
            try {
                JsonNode n = objectMapper.readTree(pv.get().getPolicySnapshotJson());
                return new PolicyFlags(
                        n.path("requireFaceVerification").asBoolean(false),
                        n.path("allowBackNavigation").asBoolean(true),
                        n.path("allowReviewBeforeSubmit").asBoolean(true),
                        n.path("enableBrowserMonitoring").asBoolean(true),
                        n.path("requireFullscreen").asBoolean(false),
                        n.path("enableContinuousAi").asBoolean(false),
                        n.path("aiCheckIntervalSeconds").asInt(45)
                );
            } catch (Exception ignored) {
            }
        }
        return new PolicyFlags(false, true, true, true, false, false, 45);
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
            return "[]";
        }
    }
}

