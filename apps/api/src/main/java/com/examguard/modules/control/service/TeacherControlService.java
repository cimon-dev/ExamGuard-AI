package com.examguard.modules.control.service;

import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.modules.attempts.entity.*;
import com.examguard.modules.attempts.repository.*;
import com.examguard.modules.attempts.service.AttemptCommandService;
import com.examguard.modules.audit.service.AuditService;
import com.examguard.modules.control.dto.ControlDtos.*;
import com.examguard.modules.control.entity.AttemptExtensionEntity;
import com.examguard.modules.control.entity.AttemptInterventionEntity;
import com.examguard.modules.control.repository.AttemptExtensionRepository;
import com.examguard.modules.control.repository.AttemptInterventionRepository;
import com.examguard.modules.exams.entity.ExamQuestionOptionEntity;
import com.examguard.modules.exams.entity.ExamVersionEntity;
import com.examguard.modules.exams.entity.ExamVersionQuestionEntity;
import com.examguard.modules.exams.repository.ExamQuestionOptionRepository;
import com.examguard.modules.exams.repository.ExamVersionQuestionRepository;
import com.examguard.modules.exams.repository.ExamVersionRepository;
import com.examguard.modules.exams.service.ExamAccessGuard;
import com.examguard.modules.incidents.dto.IncidentDtos.IncidentSummaryView;
import com.examguard.modules.incidents.dto.IncidentDtos.RecoveryActionView;
import com.examguard.modules.incidents.entity.ExamIncidentEntity;
import com.examguard.modules.incidents.repository.ExamIncidentRepository;
import com.examguard.modules.incidents.repository.RecoveryActionRepository;
import com.examguard.modules.incidents.service.IncidentService;
import com.examguard.modules.notifications.service.NotificationService;
import com.examguard.modules.proctoring.dto.ProctoringDtos.RealtimeStudentStatusMessage;
import com.examguard.modules.proctoring.entity.ProctoringAlertEntity;
import com.examguard.modules.proctoring.repository.ProctoringAlertRepository;
import com.examguard.modules.proctoring.service.EvidenceService;
import com.examguard.modules.scoring.service.ScoringService;
import com.examguard.modules.sessions.entity.ExamSessionEntity;
import com.examguard.modules.sessions.entity.ExamSessionPolicyVersionEntity;
import com.examguard.modules.sessions.entity.ExamSessionProctorEntity;
import com.examguard.modules.sessions.entity.ExamSessionStudentEntity;
import com.examguard.modules.sessions.repository.ExamSessionPolicyVersionRepository;
import com.examguard.modules.sessions.repository.ExamSessionProctorRepository;
import com.examguard.modules.sessions.repository.ExamSessionRepository;
import com.examguard.modules.sessions.repository.ExamSessionStudentRepository;
import com.examguard.modules.sessions.service.SessionAccessGuard;
import com.examguard.modules.users.entity.UserEntity;
import com.examguard.modules.users.repository.UserRepository;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.SecurityUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Teacher Exam Control Center — Time Management, Pause/Resume, Snapshot Restore,
 * Reset/Void/Reopen, Reshuffle, Exam Reissue/Replace, Reverification & Student Messaging
 * (Master Spec v2 §5.K, §6, §7).
 */
@Service
public class TeacherControlService {

    private static final Logger log = LoggerFactory.getLogger(TeacherControlService.class);
    private static final List<String> CLOSED_INCIDENT_STATUSES = List.of("RESOLVED", "CLOSED");

    private final ExamSessionRepository sessionRepository;
    private final ExamSessionStudentRepository sessionStudentRepository;
    private final ExamSessionProctorRepository sessionProctorRepository;
    private final ExamSessionPolicyVersionRepository sessionPolicyRepository;
    private final ExamAttemptRepository attemptRepository;
    private final AttemptQuestionRepository attemptQuestionRepository;
    private final StudentAnswerRepository studentAnswerRepository;
    private final AnswerHistoryRepository answerHistoryRepository;
    private final AttemptSnapshotRepository snapshotRepository;
    private final AttemptExtensionRepository extensionRepository;
    private final AttemptInterventionRepository interventionRepository;
    private final ProctoringAlertRepository alertRepository;
    private final ExamIncidentRepository incidentRepository;
    private final RecoveryActionRepository recoveryActionRepository;
    private final ExamVersionRepository examVersionRepository;
    private final ExamVersionQuestionRepository evqRepository;
    private final ExamQuestionOptionRepository eqoRepository;
    private final UserRepository userRepository;
    private final ExamAccessGuard examAccessGuard;
    private final SessionAccessGuard sessionAccessGuard;
    private final EvidenceService evidenceService;
    private final ScoringService scoringService;
    private final IncidentService incidentService;
    private final NotificationService notificationService;
    private final AuditService auditService;
    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper objectMapper;

    public TeacherControlService(
            ExamSessionRepository sessionRepository,
            ExamSessionStudentRepository sessionStudentRepository,
            ExamSessionProctorRepository sessionProctorRepository,
            ExamSessionPolicyVersionRepository sessionPolicyRepository,
            ExamAttemptRepository attemptRepository,
            AttemptQuestionRepository attemptQuestionRepository,
            StudentAnswerRepository studentAnswerRepository,
            AnswerHistoryRepository answerHistoryRepository,
            AttemptSnapshotRepository snapshotRepository,
            AttemptExtensionRepository extensionRepository,
            AttemptInterventionRepository interventionRepository,
            ProctoringAlertRepository alertRepository,
            ExamIncidentRepository incidentRepository,
            RecoveryActionRepository recoveryActionRepository,
            ExamVersionRepository examVersionRepository,
            ExamVersionQuestionRepository evqRepository,
            ExamQuestionOptionRepository eqoRepository,
            UserRepository userRepository,
            ExamAccessGuard examAccessGuard,
            SessionAccessGuard sessionAccessGuard,
            EvidenceService evidenceService,
            ScoringService scoringService,
            IncidentService incidentService,
            NotificationService notificationService,
            AuditService auditService,
            SimpMessagingTemplate messagingTemplate,
            ObjectMapper objectMapper
    ) {
        this.sessionRepository = sessionRepository;
        this.sessionStudentRepository = sessionStudentRepository;
        this.sessionProctorRepository = sessionProctorRepository;
        this.sessionPolicyRepository = sessionPolicyRepository;
        this.attemptRepository = attemptRepository;
        this.attemptQuestionRepository = attemptQuestionRepository;
        this.studentAnswerRepository = studentAnswerRepository;
        this.answerHistoryRepository = answerHistoryRepository;
        this.snapshotRepository = snapshotRepository;
        this.extensionRepository = extensionRepository;
        this.interventionRepository = interventionRepository;
        this.alertRepository = alertRepository;
        this.incidentRepository = incidentRepository;
        this.recoveryActionRepository = recoveryActionRepository;
        this.examVersionRepository = examVersionRepository;
        this.evqRepository = evqRepository;
        this.eqoRepository = eqoRepository;
        this.userRepository = userRepository;
        this.examAccessGuard = examAccessGuard;
        this.sessionAccessGuard = sessionAccessGuard;
        this.evidenceService = evidenceService;
        this.scoringService = scoringService;
        this.incidentService = incidentService;
        this.notificationService = notificationService;
        this.auditService = auditService;
        this.messagingTemplate = messagingTemplate;
        this.objectMapper = objectMapper;
    }

    // =========================================================================
    // 1. LIVE SESSION CONTROL DASHBOARD & ATTEMPT DETAIL
    // =========================================================================

    @Transactional(readOnly = true)
    public SessionControlDashboardResponse getSessionControlDashboard(
            UUID sessionId,
            String statusFilter,
            String q,
            int page,
            int size
    ) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        evidenceService.enforceSessionMonitorScope(actor, sessionId);

        ExamSessionEntity session = findSessionOrThrow(sessionId);
        List<ExamSessionStudentEntity> roster = sessionStudentRepository.findBySessionIdOrderByAssignedAtAsc(sessionId);
        List<ExamAttemptEntity> attempts = attemptRepository.findBySessionIdOrderByCreatedAtDesc(sessionId);
        List<ProctoringAlertEntity> alerts = alertRepository.findBySessionIdOrderByLastSeenAtDesc(sessionId);
        List<ExamIncidentEntity> incidents = incidentRepository.findBySessionIdOrderByOpenedAtDesc(sessionId);

        Map<UUID, ExamAttemptEntity> latestAttemptByStudent = new HashMap<>();
        for (ExamAttemptEntity a : attempts) {
            latestAttemptByStudent.putIfAbsent(a.getStudentId(), a);
        }

        Map<UUID, Integer> openAlertsByAttempt = new HashMap<>();
        int totalOpenAlerts = 0;
        for (ProctoringAlertEntity al : alerts) {
            if ("OPEN".equals(al.getStatus()) || "ACKNOWLEDGED".equals(al.getStatus())) {
                openAlertsByAttempt.merge(al.getAttemptId(), 1, Integer::sum);
                totalOpenAlerts++;
            }
        }

        Map<UUID, Integer> openIncidentsByStudent = new HashMap<>();
        int totalOpenIncidents = 0;
        for (ExamIncidentEntity inc : incidents) {
            if (!CLOSED_INCIDENT_STATUSES.contains(inc.getStatus())) {
                totalOpenIncidents++;
                if (inc.getStudentId() != null) {
                    openIncidentsByStudent.merge(inc.getStudentId(), 1, Integer::sum);
                }
            }
        }

        Set<UUID> uids = new HashSet<>();
        roster.forEach(r -> uids.add(r.getStudentId()));
        Map<UUID, UserEntity> userMap = new HashMap<>();
        userRepository.findAllById(uids).forEach(u -> userMap.put(u.getId(), u));

        Instant now = Instant.now();
        int notStarted = 0, authenticating = 0, ready = 0, inProgress = 0, interrupted = 0;
        int reconnecting = 0, paused = 0, requiresReview = 0, submitted = 0, autoSubmitted = 0;

        List<ControlStudentRow> allRows = new ArrayList<>();
        for (ExamSessionStudentEntity st : roster) {
            UserEntity u = userMap.get(st.getStudentId());
            ExamAttemptEntity att = latestAttemptByStudent.get(st.getStudentId());
            String attStatus = att != null ? att.getStatus() : "NOT_STARTED";

            switch (attStatus) {
                case "NOT_STARTED" -> notStarted++;
                case "AUTHENTICATING" -> authenticating++;
                case "READY" -> ready++;
                case "IN_PROGRESS" -> inProgress++;
                case "INTERRUPTED" -> interrupted++;
                case "RECONNECTING" -> reconnecting++;
                case "PAUSED" -> paused++;
                case "REQUIRES_REVIEW" -> requiresReview++;
                case "SUBMITTED" -> submitted++;
                case "AUTO_SUBMITTED" -> autoSubmitted++;
            }

            long rem = att != null ? computeRemainingSeconds(att, now) : 0L;
            String connState = computeConnectionState(att, now);

            allRows.add(new ControlStudentRow(
                    st.getStudentId(),
                    u != null ? u.getUsername() : "—",
                    (u != null && u.getProfile() != null) ? u.getProfile().getFullName() : "—",
                    (u != null && u.getProfile() != null) ? u.getProfile().getStudentOrStaffCode() : null,
                    st.getAccessStatus(),
                    st.getAssignedVariantCode(),
                    att != null ? att.getId() : null,
                    att != null ? att.getAttemptNo() : null,
                    attStatus,
                    rem,
                    connState,
                    att != null ? att.getRiskScore() : BigDecimal.ZERO,
                    att != null ? openAlertsByAttempt.getOrDefault(att.getId(), 0) : 0,
                    openIncidentsByStudent.getOrDefault(st.getStudentId(), 0),
                    att != null ? att.getLastHeartbeatAt() : null,
                    att != null ? att.getDeadlineAt() : null,
                    pendingReverification(att)
            ));
        }

        String cleanStatus = (statusFilter != null && !statusFilter.isBlank()) ? statusFilter.trim().toUpperCase(Locale.ROOT) : null;
        String cleanQ = (q != null && !q.isBlank()) ? q.trim().toLowerCase(Locale.ROOT) : null;

        List<ControlStudentRow> filtered = allRows.stream()
                .filter(r -> cleanStatus == null || cleanStatus.equals(r.attemptStatus()))
                .filter(r -> cleanQ == null
                        || r.fullName().toLowerCase(Locale.ROOT).contains(cleanQ)
                        || r.username().toLowerCase(Locale.ROOT).contains(cleanQ)
                        || (r.studentCode() != null && r.studentCode().toLowerCase(Locale.ROOT).contains(cleanQ)))
                .toList();

        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);
        int from = Math.min(safePage * safeSize, filtered.size());
        int to = Math.min(from + safeSize, filtered.size());
        int totalPages = filtered.isEmpty() ? 0 : (int) Math.ceil((double) filtered.size() / safeSize);

        ControlCounters counters = new ControlCounters(
                roster.size(), notStarted, authenticating, ready, inProgress,
                interrupted, reconnecting, paused, requiresReview, submitted, autoSubmitted,
                totalOpenAlerts, totalOpenIncidents
        );

        return new SessionControlDashboardResponse(
                session.getId(),
                session.getCode(),
                session.getTitle(),
                session.getStatus(),
                session.getExamVersionId(),
                sessionAccessGuard.canManage(actor, sessionId),
                mayExtendTime(actor, sessionId),
                mayPauseOrResume(actor, sessionId, "ATTEMPT_PAUSE"),
                counters,
                filtered.subList(from, to),
                safePage,
                safeSize,
                filtered.size(),
                totalPages
        );
    }

    @Transactional(readOnly = true)
    public AttemptControlDetailResponse getAttemptControlDetail(UUID attemptId) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = findAttemptOrThrow(attemptId);
        evidenceService.enforceSessionMonitorScope(actor, attempt.getSessionId());

        ExamSessionEntity session = findSessionOrThrow(attempt.getSessionId());
        UserEntity student = userRepository.findById(attempt.getStudentId()).orElse(null);

        List<AttemptQuestionEntity> aqs = attemptQuestionRepository.findByAttemptIdOrderByDisplayOrderAsc(attemptId);
        List<UUID> evqIds = aqs.stream().map(AttemptQuestionEntity::getExamVersionQuestionId).toList();
        Map<UUID, ExamVersionQuestionEntity> evqMap = new HashMap<>();
        evqRepository.findAllById(evqIds).forEach(q -> evqMap.put(q.getId(), q));

        Map<UUID, String> optLabels = new HashMap<>();
        if (!evqIds.isEmpty()) {
            eqoRepository.findByExamVersionQuestionIdInOrderByDisplayOrderAsc(evqIds)
                    .forEach(o -> optLabels.put(o.getId(), o.getLabelSnapshot()));
        }

        Map<UUID, StudentAnswerEntity> ansMap = new HashMap<>();
        studentAnswerRepository.findByAttemptId(attemptId)
                .forEach(a -> ansMap.put(a.getExamVersionQuestionId(), a));

        List<AnswerInspectionItem> answers = new ArrayList<>();
        for (AttemptQuestionEntity aq : aqs) {
            ExamVersionQuestionEntity evq = evqMap.get(aq.getExamVersionQuestionId());
            StudentAnswerEntity ans = ansMap.get(aq.getExamVersionQuestionId());
            List<UUID> selIds = ans != null ? parseUuidList(ans.getSelectedOptionIdsJson()) : List.of();
            List<String> labels = selIds.stream().map(id -> optLabels.getOrDefault(id, id.toString())).toList();
            answers.add(new AnswerInspectionItem(
                    aq.getExamVersionQuestionId(),
                    aq.getDisplayOrder(),
                    evq != null ? evq.getContentSnapshot() : "—",
                    labels,
                    ans != null ? ans.getAnswerVersion() : 0L,
                    ans != null ? ans.getSavedAt() : null
            ));
        }

        List<SnapshotView> snapshots = snapshotRepository.findByAttemptIdOrderByCreatedAtDesc(attemptId).stream()
                .map(s -> {
                    Map<String, Object> ansSnap = parseMap(s.getAnswersSnapshotJson());
                    return new SnapshotView(s.getId(), s.getSnapshotType(), ansSnap.size(),
                            parseMap(s.getTimerSnapshotJson()), s.getCreatedAt());
                })
                .toList();

        List<ExtensionView> extensions = extensionRepository.findByAttemptIdOrderByCreatedAtDesc(attemptId).stream()
                .map(e -> new ExtensionView(
                        e.getId(), e.getScope(), e.getAddedMinutes(), e.getOldDeadlineAt(), e.getNewDeadlineAt(),
                        e.getReason(), resolveName(e.getActorId()), e.getCreatedAt()
                ))
                .toList();

        List<InterventionView> interventions = interventionRepository.findByAttemptIdOrderByCreatedAtDesc(attemptId).stream()
                .map(i -> new InterventionView(
                        i.getId(), i.getActionType(), i.getReason(),
                        parseMap(i.getBeforeStateJson()), parseMap(i.getAfterStateJson()),
                        resolveName(i.getActorId()), i.getIncidentId(), i.getCreatedAt()
                ))
                .toList();

        List<IncidentSummaryView> incidents = incidentRepository.findByAttemptIdOrderByOpenedAtDesc(attemptId).stream()
                .map(inc -> new IncidentSummaryView(
                        inc.getId(), inc.getSessionId(), session.getCode(), inc.getAttemptId(), inc.getStudentId(),
                        resolveName(attempt.getStudentId()), inc.getIncidentType(), inc.getSeverity(), inc.getStatus(),
                        inc.getSummary(), null, null, inc.getOpenedAt(), inc.getResolvedAt(), inc.getClosedAt(), inc.getUpdatedAt()
                ))
                .toList();

        List<RecoveryActionView> recoveries = recoveryActionRepository.findByAttemptIdOrderByCreatedAtDesc(attemptId).stream()
                .map(r -> new RecoveryActionView(
                        r.getId(), r.getIncidentId(), r.getAttemptId(), r.getRecoveryType(), r.getOutcome(),
                        parseMap(r.getDetailsJson()), r.getActorId(),
                        r.getActorId() != null ? resolveName(r.getActorId()) : "Hệ thống", r.getCreatedAt()
                ))
                .toList();

        Instant now = Instant.now();
        return new AttemptControlDetailResponse(
                attempt.getId(),
                attempt.getSessionId(),
                attempt.getStudentId(),
                (student != null && student.getProfile() != null) ? student.getProfile().getFullName() : "—",
                (student != null && student.getProfile() != null) ? student.getProfile().getStudentOrStaffCode() : null,
                attempt.getAttemptNo(),
                attempt.getPreviousAttemptId(),
                attempt.getStatus(),
                attempt.getStartedAt(),
                attempt.getDeadlineAt(),
                computeRemainingSeconds(attempt, now),
                attempt.getExtendedSeconds(),
                attempt.getAccumulatedPauseSeconds(),
                attempt.getRiskScore(),
                pendingReverification(attempt),
                answers,
                snapshots,
                extensions,
                interventions,
                incidents,
                recoveries
        );
    }

    // =========================================================================
    // 2. TIME MANAGEMENT (Individual, Group, Session Extend + Pause/Resume + Force Submit)
    // =========================================================================

    @Transactional
    public ExtensionView extendAttemptTime(UUID attemptId, ExtendTimeRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        enforceExtendPermission(actor, attempt.getSessionId());
        enforceSameSession(req.incidentId(), attempt);

        if (!Set.of("IN_PROGRESS", "PAUSED", "INTERRUPTED", "RECONNECTING", "REQUIRES_REVIEW").contains(attempt.getStatus())) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION, "Cannot extend time for attempt in state " + attempt.getStatus());
        }

        Instant now = Instant.now();
        AttemptExtensionEntity ext = applyExtensionLocked(attempt, "INDIVIDUAL", req.minutes(), req.reason().trim(), actor.userId(), req.incidentId(), now);

        return new ExtensionView(ext.getId(), ext.getScope(), ext.getAddedMinutes(), ext.getOldDeadlineAt(),
                ext.getNewDeadlineAt(), ext.getReason(), resolveName(actor.userId()), ext.getCreatedAt());
    }

    @Transactional
    public BulkExtendResult extendSessionTime(UUID sessionId, ExtendSessionTimeRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        enforceExtendPermission(actor, sessionId);
        findSessionOrThrow(sessionId);

        String scope = req.scope().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("SESSION", "GROUP").contains(scope)) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "scope must be SESSION or GROUP");
        }

        Set<String> extendable = Set.of("IN_PROGRESS", "PAUSED", "INTERRUPTED", "RECONNECTING", "REQUIRES_REVIEW");
        // Ids only, locked in a fixed order: rows loaded first would be outdated by the running exams.
        List<UUID> candidates;
        if ("GROUP".equals(scope)) {
            if (req.attemptIds() == null || req.attemptIds().isEmpty()) {
                throw new AppException(ErrorCode.VALIDATION_FAILED, "attemptIds required for GROUP scope");
            }
            // As text the ids sort like in the database, so all bulk actions lock in the same order.
            candidates = req.attemptIds().stream().distinct().sorted(Comparator.comparing(UUID::toString)).toList();
        } else {
            candidates = attemptRepository.findIdsBySessionIdAndStatusIn(sessionId, extendable);
        }

        Instant now = Instant.now();
        int count = 0;
        for (UUID id : candidates) {
            ExamAttemptEntity locked = attemptRepository.findByIdForUpdate(id).orElse(null);
            if (locked != null && locked.getSessionId().equals(sessionId) && extendable.contains(locked.getStatus())) {
                applyExtensionLocked(locked, scope, req.minutes(), req.reason().trim(), actor.userId(), null, now);
                count++;
            }
        }
        return new BulkExtendResult(sessionId, count, req.minutes());
    }

    private AttemptExtensionEntity applyExtensionLocked(
            ExamAttemptEntity attempt,
            String scope,
            int minutes,
            String reason,
            UUID actorId,
            UUID incidentId,
            Instant now
    ) {
        Instant oldDeadline = attempt.getDeadlineAt();
        Instant base = oldDeadline != null ? oldDeadline : now;
        Instant newDeadline = base.plusSeconds(minutes * 60L);

        attempt.setDeadlineAt(newDeadline);
        attempt.setExtendedSeconds(attempt.getExtendedSeconds() + minutes * 60);
        attempt.setUpdatedAt(now);
        attemptRepository.save(attempt);

        AttemptExtensionEntity ext = new AttemptExtensionEntity();
        ext.setId(UUID.randomUUID());
        ext.setAttemptId(attempt.getId());
        ext.setSessionId(attempt.getSessionId());
        ext.setScope(scope);
        ext.setAddedMinutes(minutes);
        ext.setOldDeadlineAt(oldDeadline);
        ext.setNewDeadlineAt(newDeadline);
        ext.setReason(reason);
        ext.setActorId(actorId);
        ext.setCreatedAt(now);
        extensionRepository.save(ext);

        Map<String, Object> before = Map.of("deadlineAt", oldDeadline != null ? oldDeadline.toString() : "null");
        Map<String, Object> after = Map.of("deadlineAt", newDeadline.toString(), "addedMinutes", minutes, "scope", scope);
        recordIntervention(attempt, "EXTEND_TIME", reason, before, after, actorId, incidentId, now);
        incidentService.recordRecoveryAction(incidentId, attempt.getId(), "EXTEND", "SUCCESS",
                Map.of("addedMinutes", minutes, "reason", reason), actorId);
        auditService.record("ATTEMPT_EXTEND_TIME", "EXAM_ATTEMPT", attempt.getId().toString(), reason, before, after);

        String msg = "Giảng viên đã gia hạn thêm " + minutes + " phút cho bài làm của bạn.";
        pushStudentControl(attempt, "TIMER_UPDATED", msg, null, now);
        pushSessionStudentStatus(attempt, "EXTEND_TIME", now);
        notificationService.sendInApp(attempt.getStudentId(), "TIME_EXTENDED", "Gia hạn thời gian thi",
                msg + " Lý do: " + reason, "/student/attempts/" + attempt.getId());
        return ext;
    }

    @Transactional
    public void pauseAttempt(UUID attemptId, ReasonRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        enforcePauseResumePermission(actor, attempt.getSessionId(), true);
        enforceSameSession(req.incidentId(), attempt);

        Instant now = Instant.now();
        String prev = attempt.getStatus();
        AttemptCommandService.assertValidTransition(prev, "PAUSED");
        attempt.setStatus("PAUSED");
        attempt.setPausedAt(now);
        attempt.setPausedWithSession(false);
        attempt.setUpdatedAt(now);
        attemptRepository.save(attempt);
        createSnapshot(attempt, "CHECKPOINT", actor.userId(), now);

        String reason = req.reason().trim();
        recordIntervention(attempt, "PAUSE", reason, Map.of("status", prev), Map.of("status", "PAUSED"), actor.userId(), req.incidentId(), now);
        auditService.record("ATTEMPT_PAUSE", "EXAM_ATTEMPT", attempt.getId().toString(), reason,
                Map.of("status", prev), Map.of("status", "PAUSED"));

        pushStudentControl(attempt, "ATTEMPT_PAUSED", "Bài thi đang tạm dừng theo yêu cầu giám thị: " + reason, null, now);
        pushSessionStudentStatus(attempt, "PAUSE", now);
    }

    @Transactional
    public void resumeAttempt(UUID attemptId, ReasonRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        enforcePauseResumePermission(actor, attempt.getSessionId(), false);
        enforceSameSession(req.incidentId(), attempt);

        Instant now = Instant.now();
        String prev = attempt.getStatus();
        // The state machine also leads from SUBMITTED, READY and REQUIRES_REVIEW to IN_PROGRESS, but those
        // moves belong to reopen, start and the proctor's check-in decision, each with its own permission.
        if (!"PAUSED".equals(prev)) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION, "Only a paused attempt can be resumed, not " + prev);
        }

        int pauseSecs = attempt.getPausedAt() != null
                ? (int) Math.max(0L, Duration.between(attempt.getPausedAt(), now).getSeconds())
                : 0;
        Instant oldDeadline = attempt.getDeadlineAt();
        attempt.setStatus("IN_PROGRESS");
        attempt.setAccumulatedPauseSeconds(attempt.getAccumulatedPauseSeconds() + pauseSecs);
        if (attempt.getDeadlineAt() != null && pauseSecs > 0) {
            attempt.setDeadlineAt(attempt.getDeadlineAt().plusSeconds(pauseSecs));
        }
        attempt.setPausedAt(null);
        attempt.setPausedWithSession(false);
        attempt.setUpdatedAt(now);
        attemptRepository.save(attempt);

        String reason = req.reason().trim();
        Map<String, Object> before = Map.of("status", prev, "deadlineAt", oldDeadline != null ? oldDeadline.toString() : "null");
        Map<String, Object> after = Map.of("status", "IN_PROGRESS", "pauseCompensatedSeconds", pauseSecs,
                "deadlineAt", attempt.getDeadlineAt() != null ? attempt.getDeadlineAt().toString() : "null");
        recordIntervention(attempt, "RESUME", reason, before, after, actor.userId(), req.incidentId(), now);
        incidentService.recordRecoveryAction(req.incidentId(), attempt.getId(), "RESUME", "SUCCESS",
                Map.of("pauseCompensatedSeconds", pauseSecs, "reason", reason), actor.userId());
        auditService.record("ATTEMPT_RESUME", "EXAM_ATTEMPT", attempt.getId().toString(), reason, before, after);

        pushStudentControl(attempt, "ATTEMPT_RESUMED", "Bài thi đã được mở tiếp tục (đã bù thời gian tạm dừng).", null, now);
        pushSessionStudentStatus(attempt, "RESUME", now);
    }

    @Transactional
    public void forceSubmitAttempt(UUID attemptId, ReasonRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        sessionAccessGuard.enforceManage(actor, attempt.getSessionId());
        enforceSameSession(req.incidentId(), attempt);

        Instant now = Instant.now();
        String prev = attempt.getStatus();
        AttemptCommandService.assertValidTransition(prev, "AUTO_SUBMITTED");

        createSnapshot(attempt, "FORCE_SUBMIT", actor.userId(), now);
        attempt.setStatus("AUTO_SUBMITTED");
        attempt.setSubmittedAt(now);
        attempt.setSubmissionType("FORCE_SUBMIT");
        attempt.setUpdatedAt(now);
        attemptRepository.save(attempt);
        scoringService.scoreAttempt(attempt);

        String reason = req.reason().trim();
        recordIntervention(attempt, "FORCE_SUBMIT", reason, Map.of("status", prev), Map.of("status", "AUTO_SUBMITTED"), actor.userId(), req.incidentId(), now);
        incidentService.recordRecoveryAction(req.incidentId(), attempt.getId(), "FORCE_SUBMIT", "SUCCESS", Map.of("reason", reason), actor.userId());
        auditService.record("ATTEMPT_FORCE_SUBMIT", "EXAM_ATTEMPT", attempt.getId().toString(), reason,
                Map.of("status", prev), Map.of("status", "AUTO_SUBMITTED", "submissionType", "FORCE_SUBMIT"));

        pushStudentControl(attempt, "FORCE_SUBMITTED", "Bài thi đã được giảng viên thu bài.", null, now);
        pushSessionStudentStatus(attempt, "FORCE_SUBMIT", now);
    }

    // =========================================================================
    // 3. ATTEMPT MANAGEMENT, SNAPSHOT RESTORE, RESET, VOID, REOPEN & RETAKE
    // =========================================================================

    @Transactional
    public void restoreSnapshot(UUID attemptId, RestoreSnapshotRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        enforceControlScope(actor, attempt.getSessionId());
        enforceSameSession(req.incidentId(), attempt);

        AttemptSnapshotEntity snap = snapshotRepository.findById(req.snapshotId())
                .filter(s -> s.getAttemptId().equals(attemptId))
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Snapshot not found for attempt"));

        Instant now = Instant.now();
        Map<String, Object> snapAnswers = parseMap(snap.getAnswersSnapshotJson());
        int restoredCount = 0;

        for (Map.Entry<String, Object> entry : snapAnswers.entrySet()) {
            UUID evqId = UUID.fromString(entry.getKey());
            if (!(entry.getValue() instanceof Map<?, ?> valMap)) continue;
            Object optsObj = valMap.get("selectedOptionIds");
            List<UUID> optIds = new ArrayList<>();
            if (optsObj instanceof List<?> list) {
                for (Object o : list) {
                    optIds.add(UUID.fromString(String.valueOf(o)));
                }
            }
            String jsonSelected = writeJson(optIds);
            String idemKey = "restore-" + snap.getId() + "-" + evqId + "-" + now.toEpochMilli();

            StudentAnswerEntity ans = studentAnswerRepository
                    .findByAttemptIdAndExamVersionQuestionId(attemptId, evqId)
                    .orElseGet(() -> {
                        StudentAnswerEntity n = new StudentAnswerEntity();
                        n.setId(UUID.randomUUID());
                        n.setAttemptId(attemptId);
                        n.setExamVersionQuestionId(evqId);
                        n.setAnswerVersion(0L);
                        return n;
                    });
            long nextVer = ans.getAnswerVersion() + 1;
            ans.setSelectedOptionIdsJson(jsonSelected);
            ans.setAnswerVersion(nextVer);
            ans.setLastIdempotencyKey(idemKey);
            ans.setSavedAt(now);
            studentAnswerRepository.save(ans);

            AnswerHistoryEntity hist = new AnswerHistoryEntity();
            hist.setId(UUID.randomUUID());
            hist.setAttemptId(attemptId);
            hist.setExamVersionQuestionId(evqId);
            hist.setSelectedOptionIdsJson(jsonSelected);
            hist.setAnswerVersion(nextVer);
            hist.setIdempotencyKey(idemKey);
            hist.setRecordedAt(now);
            answerHistoryRepository.save(hist);
            restoredCount++;
        }

        String reason = req.reason().trim();
        recordIntervention(attempt, "RESTORE_SNAPSHOT", reason,
                Map.of("snapshotId", snap.getId().toString()),
                Map.of("restoredAnswers", restoredCount), actor.userId(), req.incidentId(), now);
        incidentService.recordRecoveryAction(req.incidentId(), attemptId, "RESTORE_SNAPSHOT", "SUCCESS",
                Map.of("snapshotId", snap.getId().toString(), "restoredAnswers", restoredCount, "reason", reason), actor.userId());
        auditService.record("ATTEMPT_RESTORE_SNAPSHOT", "EXAM_ATTEMPT", attemptId.toString(), reason,
                Map.of("snapshotId", snap.getId().toString()), Map.of("restoredAnswers", restoredCount));
        // Otherwise the open paper keeps showing the old choices as saved.
        pushStudentControl(attempt, "ANSWERS_RESTORED", "Giám thị đã khôi phục bài làm của bạn về một bản đã lưu trước đó.", null, now);
    }

    @Transactional
    public ResetAttemptResult resetAttempt(UUID attemptId, ResetAttemptRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity oldAttempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        sessionAccessGuard.enforceManage(actor, oldAttempt.getSessionId());
        enforceSameSession(req.incidentId(), oldAttempt);

        ExamSessionEntity session = findSessionOrThrow(oldAttempt.getSessionId());
        Instant now = Instant.now();
        String prev = oldAttempt.getStatus();
        String oldTargetStatus = req.voidOldAttempt() ? "VOIDED" : "RESET";
        AttemptCommandService.assertValidTransition(prev, oldTargetStatus);

        // Preserve full history via PRE_RESET snapshot — NEVER hard-delete old answers/snapshots!
        createSnapshot(oldAttempt, "PRE_RESET", actor.userId(), now);
        oldAttempt.setStatus(oldTargetStatus);
        oldAttempt.setUpdatedAt(now);
        attemptRepository.save(oldAttempt);

        int nextNo = attemptRepository.findBySessionIdAndStudentIdOrderByAttemptNoDesc(session.getId(), oldAttempt.getStudentId())
                .stream().mapToInt(ExamAttemptEntity::getAttemptNo).max().orElse(oldAttempt.getAttemptNo()) + 1;

        boolean requireFace = isFaceRequired(session);
        ExamAttemptEntity fresh = new ExamAttemptEntity();
        fresh.setId(UUID.randomUUID());
        fresh.setSessionId(session.getId());
        fresh.setExamVersionId(oldAttempt.getExamVersionId());
        fresh.setStudentId(oldAttempt.getStudentId());
        fresh.setAttemptNo(nextNo);
        fresh.setPreviousAttemptId(oldAttempt.getId());
        fresh.setStatus(requireFace ? "AUTHENTICATING" : "READY");
        fresh.setCheckedInAt(now);
        fresh.setRiskScore(BigDecimal.ZERO);
        fresh.setCreatedAt(now);
        fresh.setUpdatedAt(now);
        attemptRepository.save(fresh);

        String reason = req.reason().trim();
        Map<String, Object> before = Map.of("oldAttemptId", oldAttempt.getId().toString(), "status", prev);
        Map<String, Object> after = Map.of("oldStatus", oldTargetStatus, "newAttemptId", fresh.getId().toString(), "newAttemptNo", nextNo);
        recordIntervention(oldAttempt, "RESET", reason, before, after, actor.userId(), req.incidentId(), now);
        incidentService.recordRecoveryAction(req.incidentId(), oldAttempt.getId(), "RESET", "SUCCESS",
                Map.of("newAttemptId", fresh.getId().toString(), "reason", reason), actor.userId());
        auditService.record("ATTEMPT_RESET", "EXAM_ATTEMPT", oldAttempt.getId().toString(), reason, before, after);

        pushStudentControl(oldAttempt, "ATTEMPT_RESET", "Giảng viên đã cấp lượt thi mới thay thế cho bạn.", fresh.getId(), now);
        pushSessionStudentStatus(fresh, "RESET", now);
        notificationService.sendInApp(oldAttempt.getStudentId(), "ATTEMPT_RESET", "Đã cấp lượt thi mới",
                "Lượt thi trước đã được đặt lại. Vui lòng vào ca thi để bắt đầu lượt mới. Lý do: " + reason,
                "/student/sessions");

        return new ResetAttemptResult(oldAttempt.getId(), oldTargetStatus, fresh.getId(), nextNo, fresh.getStatus());
    }

    @Transactional
    public void voidAttempt(UUID attemptId, ReasonRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        sessionAccessGuard.enforceManage(actor, attempt.getSessionId());
        enforceSameSession(req.incidentId(), attempt);

        Instant now = Instant.now();
        String prev = attempt.getStatus();
        AttemptCommandService.assertValidTransition(prev, "VOIDED");
        attempt.setStatus("VOIDED");
        attempt.setUpdatedAt(now);
        attemptRepository.save(attempt);

        String reason = req.reason().trim();
        recordIntervention(attempt, "VOID", reason, Map.of("status", prev), Map.of("status", "VOIDED"), actor.userId(), req.incidentId(), now);
        incidentService.recordRecoveryAction(req.incidentId(), attemptId, "VOID", "SUCCESS", Map.of("reason", reason), actor.userId());
        auditService.record("ATTEMPT_VOID", "EXAM_ATTEMPT", attemptId.toString(), reason,
                Map.of("status", prev), Map.of("status", "VOIDED"));

        pushStudentControl(attempt, "ATTEMPT_VOIDED", "Lượt thi này đã bị hủy hiệu lực theo quyết định giảng viên.", null, now);
        pushSessionStudentStatus(attempt, "VOID", now);
        notificationService.sendInApp(attempt.getStudentId(), "ATTEMPT_VOIDED", "Hủy hiệu lực lượt thi",
                "Lượt thi của bạn đã bị hủy hiệu lực. Lý do: " + reason, "/student/sessions");
    }

    @Transactional
    public void reopenAttempt(UUID attemptId, ReopenAttemptRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        sessionAccessGuard.enforceManage(actor, attempt.getSessionId());
        enforceSameSession(req.incidentId(), attempt);

        Instant now = Instant.now();
        String prev = attempt.getStatus();
        if (!"SUBMITTED".equals(prev) && !"AUTO_SUBMITTED".equals(prev)) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION, "Only SUBMITTED/AUTO_SUBMITTED attempt can be reopened");
        }
        AttemptCommandService.assertValidTransition(prev, "IN_PROGRESS");

        Instant newDeadline = now.plusSeconds(req.extraMinutes() * 60L);
        attempt.setStatus("IN_PROGRESS");
        attempt.setDeadlineAt(newDeadline);
        attempt.setPausedAt(null);
        attempt.setPausedWithSession(false);
        attempt.setSubmittedAt(null);
        attempt.setSubmissionType(null);
        attempt.setReverifyRequestedAt(null);
        attempt.setReverifyReason(null);
        attempt.setExtendedSeconds(attempt.getExtendedSeconds() + req.extraMinutes() * 60);
        attempt.setUpdatedAt(now);
        attemptRepository.save(attempt);
        boolean scoreWithdrawn = scoringService.withdrawPublishedResult(attemptId);

        String reason = req.reason().trim();
        Map<String, Object> before = Map.of("status", prev, "scorePublished", scoreWithdrawn);
        Map<String, Object> after = Map.of("status", "IN_PROGRESS", "newDeadlineAt", newDeadline.toString(), "scorePublished", false);
        recordIntervention(attempt, "REOPEN", reason, before, after, actor.userId(), req.incidentId(), now);
        auditService.record("ATTEMPT_REOPEN", "EXAM_ATTEMPT", attemptId.toString(), reason, before, after);

        pushStudentControl(attempt, "TIMER_UPDATED", "Giảng viên đã mở lại bài làm với " + req.extraMinutes() + " phút.", null, now);
        pushSessionStudentStatus(attempt, "REOPEN", now);
        notificationService.sendInApp(attempt.getStudentId(), "ATTEMPT_REOPENED", "Mở lại bài thi",
                "Bài thi của bạn đã được mở lại trong " + req.extraMinutes() + " phút. Lý do: " + reason,
                "/student/attempts/" + attemptId);
    }

    @Transactional
    public void grantRetake(UUID sessionId, UUID studentId, ReasonRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        sessionAccessGuard.enforceManage(actor, sessionId);

        attemptRepository.lockEntry(sessionId, studentId);
        ExamSessionStudentEntity st = sessionStudentRepository.findBySessionIdAndStudentId(sessionId, studentId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Student not enrolled in session"));
        String prev = st.getAccessStatus();
        if (Set.of("LOCKED", "REMOVED").contains(prev)) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION, "Cannot grant a retake while the student is " + prev);
        }
        st.setAccessStatus("RETAKE_GRANTED");
        sessionStudentRepository.save(st);

        auditService.record("SESSION_GRANT_RETAKE", "EXAM_SESSION_STUDENT", st.getId().toString(), req.reason().trim(),
                Map.of("accessStatus", prev), Map.of("accessStatus", "RETAKE_GRANTED"));
        notificationService.sendInApp(studentId, "RETAKE_GRANTED", "Được cấp quyền thi lại",
                "Giảng viên đã cấp thêm lượt thi lại cho bạn. Lý do: " + req.reason().trim(), "/student/sessions");
    }

    // =========================================================================
    // 4. EXAM CONFIGURATION CONTROL (Reshuffle preserving UUID mapping + Reissue/Replace Exam)
    // =========================================================================

    @Transactional
    public void reshuffleAttempt(UUID attemptId, ReasonRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        sessionAccessGuard.enforceManage(actor, attempt.getSessionId());
        enforceSameSession(req.incidentId(), attempt);

        if (!Set.of("IN_PROGRESS", "PAUSED", "INTERRUPTED", "RECONNECTING").contains(attempt.getStatus())) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION, "Cannot reshuffle attempt in state " + attempt.getStatus());
        }

        List<AttemptQuestionEntity> aqs = new ArrayList<>(attemptQuestionRepository.findByAttemptIdOrderByDisplayOrderAsc(attemptId));
        if (aqs.isEmpty()) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "No attempt questions to reshuffle");
        }

        Random rng = new Random();
        if (aqs.size() > 1) {
            // Rotate / shuffle display order while keeping examVersionQuestionId & option UUIDs intact
            Collections.reverse(aqs);
            if (aqs.size() > 2) {
                Collections.shuffle(aqs, rng);
            }
        }
        int order = 1;
        for (AttemptQuestionEntity aq : aqs) {
            aq.setDisplayOrder(order++);
            List<UUID> optOrder = new ArrayList<>(parseUuidList(aq.getOptionOrderJson()));
            if (optOrder.size() > 1) {
                Collections.rotate(optOrder, 1);
                aq.setOptionOrderJson(writeJson(optOrder));
            }
        }
        attemptQuestionRepository.saveAll(aqs);

        Instant now = Instant.now();
        String reason = req.reason().trim();
        recordIntervention(attempt, "RESHUFFLE", reason, Map.of("questionCount", aqs.size()),
                Map.of("reshuffled", true, "idMappingPreserved", true), actor.userId(), req.incidentId(), now);
        auditService.record("EXAM_RESHUFFLE", "EXAM_ATTEMPT", attemptId.toString(), reason,
                null, Map.of("questionCount", aqs.size(), "idMappingPreserved", true));

        pushStudentControl(attempt, "ATTEMPT_RESHUFFLED", "Thứ tự câu hỏi và đáp án đã được trộn lại (các đáp án đã chọn vẫn giữ nguyên).", null, now);
    }

    @Transactional
    public ResetAttemptResult reissueExam(UUID attemptId, ReissueExamRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity oldAttempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        sessionAccessGuard.enforceManage(actor, oldAttempt.getSessionId());
        enforceSameSession(req.incidentId(), oldAttempt);

        ExamVersionEntity targetVer = examVersionRepository.findById(req.targetExamVersionId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Target exam version not found"));
        ExamSessionEntity session = findSessionOrThrow(oldAttempt.getSessionId());
        // The session keeps running on its own frozen version even after a newer one has replaced it.
        if (!targetVer.getId().equals(session.getExamVersionId())) {
            if (!"PUBLISHED".equals(targetVer.getStatus())) {
                throw new AppException(ErrorCode.EXAM_VERSION_NOT_PUBLISHED, "Reissued exam version must be PUBLISHED");
            }
            examAccessGuard.enforceVersionUsable(actor, targetVer);
        }
        Instant now = Instant.now();
        String prev = oldAttempt.getStatus();
        AttemptCommandService.assertValidTransition(prev, "VOIDED");

        createSnapshot(oldAttempt, "PRE_RESET", actor.userId(), now);
        oldAttempt.setStatus("VOIDED");
        oldAttempt.setUpdatedAt(now);
        attemptRepository.save(oldAttempt);

        int nextNo = attemptRepository.findBySessionIdAndStudentIdOrderByAttemptNoDesc(session.getId(), oldAttempt.getStudentId())
                .stream().mapToInt(ExamAttemptEntity::getAttemptNo).max().orElse(oldAttempt.getAttemptNo()) + 1;

        boolean requireFace = isFaceRequired(session);
        ExamAttemptEntity fresh = new ExamAttemptEntity();
        fresh.setId(UUID.randomUUID());
        fresh.setSessionId(session.getId());
        fresh.setExamVersionId(targetVer.getId());
        fresh.setStudentId(oldAttempt.getStudentId());
        fresh.setAttemptNo(nextNo);
        fresh.setPreviousAttemptId(oldAttempt.getId());
        fresh.setStatus(requireFace ? "AUTHENTICATING" : "READY");
        fresh.setCheckedInAt(now);
        fresh.setRiskScore(BigDecimal.ZERO);
        fresh.setCreatedAt(now);
        fresh.setUpdatedAt(now);
        attemptRepository.save(fresh);

        String reason = req.reason().trim();
        Map<String, Object> before = Map.of("oldExamVersionId", oldAttempt.getExamVersionId().toString(), "oldAttemptId", oldAttempt.getId().toString());
        Map<String, Object> after = Map.of("newExamVersionId", targetVer.getId().toString(), "newAttemptId", fresh.getId().toString());
        recordIntervention(oldAttempt, "REISSUE_EXAM", reason, before, after, actor.userId(), req.incidentId(), now);
        incidentService.recordRecoveryAction(req.incidentId(), oldAttempt.getId(), "REISSUE_EXAM", "SUCCESS",
                Map.of("newAttemptId", fresh.getId().toString(), "newExamVersionId", targetVer.getId().toString(), "reason", reason), actor.userId());
        auditService.record("EXAM_REISSUE", "EXAM_ATTEMPT", oldAttempt.getId().toString(), reason, before, after);

        pushStudentControl(oldAttempt, "ATTEMPT_RESET", "Giảng viên đã cấp phát phiên bản đề mới cho bạn.", fresh.getId(), now);
        pushSessionStudentStatus(fresh, "REISSUE_EXAM", now);
        notificationService.sendInApp(oldAttempt.getStudentId(), "EXAM_REISSUED", "Cấp phát lại đề thi",
                "Giảng viên đã cấp phát đề thi mới cho lượt làm bài của bạn. Lý do: " + reason, "/student/sessions");

        return new ResetAttemptResult(oldAttempt.getId(), "VOIDED", fresh.getId(), nextNo, fresh.getStatus());
    }

    // =========================================================================
    // 5. PROCTORING CONTROLS (Reverification, Message, Lock/Unlock Access)
    // =========================================================================

    @Transactional
    public void requestReverification(UUID attemptId, ReasonRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        enforceControlScope(actor, attempt.getSessionId());
        enforceSameSession(req.incidentId(), attempt);
        if (!AttemptCommandService.IN_EXAM_STATES.contains(attempt.getStatus())) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION,
                    "Cannot request reverification in state " + attempt.getStatus());
        }

        Instant now = Instant.now();
        String reason = req.reason().trim();
        attempt.setReverifyRequestedAt(now);
        attempt.setReverifyReason(reason);
        attempt.setUpdatedAt(now);
        attemptRepository.save(attempt);

        recordIntervention(attempt, "FORCE_REVERIFY", reason, Map.of("status", attempt.getStatus()),
                Map.of("reverificationRequested", true), actor.userId(), req.incidentId(), now);
        auditService.record("ATTEMPT_REQUEST_REVERIFY", "EXAM_ATTEMPT", attemptId.toString(), reason, null, Map.of("requested", true));

        pushStudentControl(attempt, "FORCE_REVERIFY", "Giám thị yêu cầu bạn xác thực khuôn mặt lại: " + reason, null, now);
        pushSessionStudentStatus(attempt, "FORCE_REVERIFY", now);
        notificationService.sendInApp(attempt.getStudentId(), "REVERIFY_REQUIRED", "Yêu cầu xác thực khuôn mặt lại",
                "Giám thị yêu cầu bạn xác thực lại khuôn mặt. Lý do: " + reason, "/student/attempts/" + attemptId);
    }

    /**
     * Closes the open re-verification request once there is a final outcome. The outcome is only
     * reported to the teacher: the attempt keeps running whatever the AI decided (Principle #5).
     */
    @Transactional
    public void completeReverification(UUID attemptId, String decision) {
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        if (attempt.getReverifyRequestedAt() == null) {
            return;
        }
        settleReverification(attempt, decision, attempt.getReverifyReason(), attempt.getStudentId(), Instant.now());
    }

    /** A member of staff checked the student in person, for instance because the machine has no working camera. */
    @Transactional
    public void confirmIdentity(UUID attemptId, ReasonRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        enforceControlScope(actor, attempt.getSessionId());
        enforceSameSession(req.incidentId(), attempt);
        if (pendingReverification(attempt) == null) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION, "No open reverification request");
        }

        Instant now = Instant.now();
        String reason = req.reason().trim();
        settleReverification(attempt, "CONFIRMED_IN_PERSON", reason, actor.userId(), now);
        recordIntervention(attempt, "CONFIRM_IDENTITY", reason, Map.of("reverifyPending", true),
                Map.of("reverifyPending", false), actor.userId(), req.incidentId(), now);
        pushStudentControl(attempt, "REVERIFY_CLOSED", "Giám thị đã xác nhận danh tính của bạn.", null, now);
    }

    private void settleReverification(ExamAttemptEntity attempt, String decision, String reason, UUID actorId, Instant now) {
        UUID attemptId = attempt.getId();
        attempt.setReverifyRequestedAt(null);
        attempt.setReverifyReason(null);
        attempt.setUpdatedAt(now);
        attemptRepository.save(attempt);

        UUID incidentId = interventionRepository.findByAttemptIdOrderByCreatedAtDesc(attemptId).stream()
                .filter(i -> "FORCE_REVERIFY".equals(i.getActionType()))
                .findFirst()
                .map(AttemptInterventionEntity::getIncidentId)
                .orElse(null);
        boolean passed = Set.of("VERIFIED", "CONFIRMED_IN_PERSON").contains(decision);
        incidentService.recordRecoveryAction(incidentId, attemptId, "REVERIFY", passed ? "SUCCESS" : "FAILED",
                Map.of("decision", decision, "reason", reason), actorId);
        auditService.record("ATTEMPT_REVERIFY_RESULT", "EXAM_ATTEMPT", attemptId.toString(), reason,
                Map.of("reverifyPending", true), Map.of("reverifyPending", false, "decision", decision));
        pushSessionStudentStatus(attempt, passed ? "REVERIFY_PASSED" : "REVERIFY_FAILED", now);
    }

    @Transactional
    public void sendStudentMessage(UUID attemptId, SendMessageRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = findAttemptOrThrow(attemptId);
        enforceControlScope(actor, attempt.getSessionId());

        Instant now = Instant.now();
        recordIntervention(attempt, "MESSAGE", req.reason().trim(), null, Map.of("message", req.message().trim()), actor.userId(), null, now);
        auditService.record("ATTEMPT_SEND_MESSAGE", "EXAM_ATTEMPT", attemptId.toString(), req.reason().trim(),
                null, Map.of("messageLength", req.message().trim().length()));

        pushStudentControl(attempt, "TEACHER_MESSAGE", req.message().trim(), null, now);
        notificationService.sendInApp(attempt.getStudentId(), "TEACHER_INSTRUCTION", "Hướng dẫn từ giảng viên",
                req.message().trim(), "/student/attempts/" + attemptId);
    }

    @Transactional
    public void setStudentAccess(UUID sessionId, UUID studentId, StudentAccessRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        sessionAccessGuard.enforceManage(actor, sessionId);

        String act = req.action().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("LOCK", "UNLOCK").contains(act)) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "action must be LOCK or UNLOCK");
        }
        attemptRepository.lockEntry(sessionId, studentId);
        ExamSessionStudentEntity st = sessionStudentRepository.findBySessionIdAndStudentId(sessionId, studentId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Student not in session"));

        String prev = st.getAccessStatus();
        boolean lock = "LOCK".equals(act);
        if ("REMOVED".equals(prev) || lock == "LOCKED".equals(prev)) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION, "Cannot " + act + " a student who is " + prev);
        }
        String next = lock ? "LOCKED" : Objects.requireNonNullElse(st.getStatusBeforeLock(), "ALLOWED");
        st.setStatusBeforeLock(lock ? prev : null);
        st.setAccessStatus(next);
        sessionStudentRepository.save(st);

        Instant now = Instant.now();
        List<ExamAttemptEntity> attempts = attemptRepository.findBySessionIdAndStudentIdOrderByAttemptNoDesc(sessionId, studentId);
        if (!attempts.isEmpty()) {
            recordIntervention(attempts.get(0), act, req.reason().trim(), Map.of("accessStatus", prev), Map.of("accessStatus", next), actor.userId(), null, now);
            if (lock) {
                pushStudentControl(attempts.get(0), "ACCESS_LOCKED", "Quyền truy cập ca thi tạm thời bị khóa: " + req.reason().trim(), null, now);
            } else {
                pushStudentControl(attempts.get(0), "ACCESS_UNLOCKED", "Quyền vào ca thi đã được mở lại.", null, now);
            }
            pushSessionStudentStatus(attempts.get(0), act, now);
        }
        auditService.record("STUDENT_ACCESS_" + act, "EXAM_SESSION_STUDENT", st.getId().toString(), req.reason().trim(),
                Map.of("accessStatus", prev), Map.of("accessStatus", next));
    }

    // =========================================================================
    // HELPERS & PERMISSION/SCOPE CHECKS
    // =========================================================================

    private static Instant pendingReverification(ExamAttemptEntity attempt) {
        return attempt != null && AttemptCommandService.IN_EXAM_STATES.contains(attempt.getStatus())
                ? attempt.getReverifyRequestedAt()
                : null;
    }

    private void enforceControlScope(ExamGuardPrincipal actor, UUID sessionId) {
        evidenceService.enforceSessionMonitorScope(actor, sessionId);
    }

    /** An incident may only be linked to an attempt of its own session. */
    private void enforceSameSession(UUID incidentId, ExamAttemptEntity attempt) {
        if (incidentId != null && incidentRepository.findById(incidentId)
                .filter(i -> i.getSessionId().equals(attempt.getSessionId()))
                .isEmpty()) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Incident not found in this exam session");
        }
    }

    /** The account-wide permission counts only in sessions the actor manages; elsewhere the assignment decides. */
    private void enforceExtendPermission(ExamGuardPrincipal actor, UUID sessionId) {
        enforceControlScope(actor, sessionId);
        if (!mayExtendTime(actor, sessionId)) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "Missing permission to extend exam time");
        }
    }

    private boolean mayExtendTime(ExamGuardPrincipal actor, UUID sessionId) {
        return (sessionAccessGuard.canManage(actor, sessionId) && actor.hasPermission("ATTEMPT_EXTEND_TIME"))
                || sessionProctorRepository.findBySessionIdAndUserId(sessionId, actor.userId())
                        .map(ExamSessionProctorEntity::isCanExtendTime)
                        .orElse(false);
    }

    private void enforcePauseResumePermission(ExamGuardPrincipal actor, UUID sessionId, boolean isPause) {
        enforceControlScope(actor, sessionId);
        if (!mayPauseOrResume(actor, sessionId, isPause ? "ATTEMPT_PAUSE" : "ATTEMPT_RESUME")) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "Missing permission to pause/resume attempt");
        }
    }

    private boolean mayPauseOrResume(ExamGuardPrincipal actor, UUID sessionId, String permission) {
        return (sessionAccessGuard.canManage(actor, sessionId) && actor.hasPermission(permission))
                || sessionProctorRepository.findBySessionIdAndUserId(sessionId, actor.userId())
                        .map(ExamSessionProctorEntity::isCanPauseResume)
                        .orElse(false);
    }

    private void recordIntervention(
            ExamAttemptEntity attempt,
            String actionType,
            String reason,
            Object before,
            Object after,
            UUID actorId,
            UUID incidentId,
            Instant now
    ) {
        AttemptInterventionEntity entity = new AttemptInterventionEntity();
        entity.setId(UUID.randomUUID());
        entity.setAttemptId(attempt.getId());
        entity.setSessionId(attempt.getSessionId());
        entity.setActionType(actionType);
        entity.setReason(reason);
        entity.setBeforeStateJson(writeJson(before));
        entity.setAfterStateJson(writeJson(after));
        entity.setActorId(actorId);
        entity.setIncidentId(incidentId);
        entity.setCreatedAt(now);
        interventionRepository.save(entity);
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

    private void pushStudentControl(ExamAttemptEntity attempt, String command, String message, UUID newAttemptId, Instant now) {
        StudentControlCommandMessage payload = new StudentControlCommandMessage(
                command, attempt.getId(), attempt.getStatus(), attempt.getDeadlineAt(),
                computeRemainingSeconds(attempt, now), message, newAttemptId, now
        );
        UUID attemptId = attempt.getId();
        String studentId = attempt.getStudentId().toString();
        afterCommit(() -> {
            messagingTemplate.convertAndSend("/topic/attempts/" + attemptId + "/control", payload);
            messagingTemplate.convertAndSendToUser(studentId, "/queue/attempt/" + attemptId + "/control", payload);
        });
    }

    /** The student reloads as soon as a command arrives, so it must not overtake the change it announces. */
    private static void afterCommit(Runnable push) {
        Runnable safePush = () -> {
            try {
                push.run();
            } catch (RuntimeException ex) {
                log.warn("Realtime push failed: {}", ex.getMessage());
            }
        };
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            safePush.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                safePush.run();
            }
        });
    }

    private void pushSessionStudentStatus(ExamAttemptEntity attempt, String signal, Instant now) {
        int openAlerts = (int) alertRepository.findByAttemptIdOrderByLastSeenAtDesc(attempt.getId()).stream()
                .filter(a -> "OPEN".equals(a.getStatus()) || "ACKNOWLEDGED".equals(a.getStatus()))
                .count();
        RealtimeStudentStatusMessage payload = new RealtimeStudentStatusMessage(
                attempt.getSessionId(), attempt.getId(), attempt.getStudentId(),
                attempt.getStatus(), attempt.getRiskScore(), openAlerts, signal, now);
        afterCommit(() -> messagingTemplate.convertAndSend(
                "/topic/sessions/" + payload.sessionId() + "/student-status", payload));
    }

    private boolean isFaceRequired(ExamSessionEntity session) {
        Optional<ExamSessionPolicyVersionEntity> pv = sessionPolicyRepository
                .findBySessionIdAndVersionNo(session.getId(), session.getActivePolicyVersionNo());
        if (pv.isPresent()) {
            try {
                JsonNode n = objectMapper.readTree(pv.get().getPolicySnapshotJson());
                return n.path("requireFaceVerification").asBoolean(false);
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    private long computeRemainingSeconds(ExamAttemptEntity attempt, Instant now) {
        if (attempt.getDeadlineAt() == null) return 0L;
        if ("PAUSED".equals(attempt.getStatus()) && attempt.getPausedAt() != null) {
            return Math.max(0L, Duration.between(attempt.getPausedAt(), attempt.getDeadlineAt()).getSeconds());
        }
        if (Set.of("SUBMITTED", "AUTO_SUBMITTED", "EXPIRED", "VOIDED", "RESET").contains(attempt.getStatus())) {
            return 0L;
        }
        return Math.max(0L, Duration.between(now, attempt.getDeadlineAt()).getSeconds());
    }

    private String computeConnectionState(ExamAttemptEntity att, Instant now) {
        if (att == null || !"IN_PROGRESS".equals(att.getStatus())) return "OFFLINE";
        if (att.getLastHeartbeatAt() == null) return "STALE";
        long ageSecs = Duration.between(att.getLastHeartbeatAt(), now).getSeconds();
        if (ageSecs <= 35) return "ONLINE";
        if (ageSecs <= 90) return "STALE";
        return "OFFLINE";
    }

    private ExamSessionEntity findSessionOrThrow(UUID id) {
        return sessionRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam session not found"));
    }

    private ExamAttemptEntity findAttemptOrThrow(UUID id) {
        return attemptRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
    }

    private String resolveName(UUID userId) {
        return userRepository.findById(userId)
                .map(u -> (u.getProfile() != null && u.getProfile().getFullName() != null)
                        ? u.getProfile().getFullName()
                        : u.getUsername())
                .orElse("—");
    }

    private List<UUID> parseUuidList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private Map<String, Object> parseMap(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private String writeJson(Object obj) {
        if (obj == null) return null;
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            return "{}";
        }
    }
}

