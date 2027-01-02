package com.examguard.modules.sessions.service;

import com.examguard.common.dto.PageResponse;
import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.modules.audit.service.AuditService;
import com.examguard.modules.attempts.entity.ExamAttemptEntity;
import com.examguard.modules.attempts.repository.ExamAttemptRepository;
import com.examguard.modules.attempts.service.AttemptCommandService;
import com.examguard.modules.attempts.service.CountedAttempts;
import com.examguard.modules.exams.entity.ExamPolicyEntity;
import com.examguard.modules.exams.entity.ExamVersionEntity;
import com.examguard.modules.exams.repository.ExamPolicyRepository;
import com.examguard.modules.exams.repository.ExamVersionQuestionRepository;
import com.examguard.modules.exams.repository.ExamVersionRepository;
import com.examguard.modules.exams.service.ExamAccessGuard;
import com.examguard.modules.organization.entity.ClassStudentEntity;
import com.examguard.modules.organization.repository.ClassStudentRepository;
import com.examguard.modules.scoring.service.ScoringService;
import com.examguard.modules.sessions.dto.SessionDtos.*;
import com.examguard.modules.sessions.entity.*;
import com.examguard.modules.sessions.repository.*;
import com.examguard.modules.users.entity.UserEntity;
import com.examguard.modules.users.repository.UserRepository;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.SecurityUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Service
public class ExamSessionService {

    // Master Spec v2 §5.E / state-machines-and-liveness.md — Strict 8-state machine
    private static final Map<String, Set<String>> SESSION_TRANSITIONS = Map.of(
            "DRAFT", Set.of("SCHEDULED", "CANCELLED"),
            "SCHEDULED", Set.of("READY", "CANCELLED"),
            "READY", Set.of("LIVE", "CANCELLED"),
            "LIVE", Set.of("PAUSED", "CLOSED"),
            "PAUSED", Set.of("LIVE", "CLOSED"),
            "CLOSED", Set.of("ARCHIVED"),
            "CANCELLED", Set.of("ARCHIVED"),
            "ARCHIVED", Set.of()
    );

    private final ExamSessionRepository sessionRepository;
    private final ExamSessionStudentRepository sessionStudentRepository;
    private final ExamSessionProctorRepository sessionProctorRepository;
    private final ExamSessionPolicyVersionRepository policyVersionRepository;
    private final ExamVersionRepository examVersionRepository;
    private final ExamVersionQuestionRepository evqRepository;
    private final ExamPolicyRepository examPolicyRepository;
    private final ExamAttemptRepository attemptRepository;
    private final ClassStudentRepository classStudentRepository;
    private final UserRepository userRepository;
    private final SessionAccessGuard sessionAccessGuard;
    private final ExamAccessGuard examAccessGuard;
    private final AttemptCommandService attemptCommandService;
    private final ScoringService scoringService;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    public ExamSessionService(
            ExamSessionRepository sessionRepository,
            ExamSessionStudentRepository sessionStudentRepository,
            ExamSessionProctorRepository sessionProctorRepository,
            ExamSessionPolicyVersionRepository policyVersionRepository,
            ExamVersionRepository examVersionRepository,
            ExamVersionQuestionRepository evqRepository,
            ExamPolicyRepository examPolicyRepository,
            ExamAttemptRepository attemptRepository,
            ClassStudentRepository classStudentRepository,
            UserRepository userRepository,
            SessionAccessGuard sessionAccessGuard,
            ExamAccessGuard examAccessGuard,
            AttemptCommandService attemptCommandService,
            ScoringService scoringService,
            AuditService auditService,
            ObjectMapper objectMapper
    ) {
        this.sessionRepository = sessionRepository;
        this.sessionStudentRepository = sessionStudentRepository;
        this.sessionProctorRepository = sessionProctorRepository;
        this.policyVersionRepository = policyVersionRepository;
        this.examVersionRepository = examVersionRepository;
        this.evqRepository = evqRepository;
        this.examPolicyRepository = examPolicyRepository;
        this.attemptRepository = attemptRepository;
        this.classStudentRepository = classStudentRepository;
        this.userRepository = userRepository;
        this.sessionAccessGuard = sessionAccessGuard;
        this.examAccessGuard = examAccessGuard;
        this.attemptCommandService = attemptCommandService;
        this.scoringService = scoringService;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public PageResponse<SessionSummaryResponse> searchSessions(String status, String q, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);
        String cleanStatus = trimToNull(status);
        String cleanQ = trimToNull(q);
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();

        Specification<ExamSessionEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (!actor.hasRole("ADMIN")) {
                Subquery<Integer> assigned = query.subquery(Integer.class);
                Root<ExamSessionProctorEntity> proctor = assigned.from(ExamSessionProctorEntity.class);
                assigned.select(cb.literal(1)).where(
                        cb.equal(proctor.get("sessionId"), root.get("id")),
                        cb.equal(proctor.get("userId"), actor.userId())
                );
                predicates.add(cb.or(cb.equal(root.get("createdBy"), actor.userId()), cb.exists(assigned)));
            }
            if (cleanStatus != null) {
                predicates.add(cb.equal(root.get("status"), cleanStatus.toUpperCase(Locale.ROOT)));
            }
            if (cleanQ != null) {
                String pattern = "%" + cleanQ.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("code")), pattern),
                        cb.like(cb.lower(root.get("title")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        var result = sessionRepository.findAll(spec, PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt")));
        return PageResponse.from(result, this::toSummary);
    }

    @Transactional(readOnly = true)
    public SessionDetailResponse getSessionDetail(UUID sessionId) {
        ExamSessionEntity session = findSessionOrThrow(sessionId);
        sessionAccessGuard.enforceView(SecurityUtils.requirePrincipal(), sessionId);
        return buildSessionDetail(session);
    }

    private SessionDetailResponse buildSessionDetail(ExamSessionEntity session) {
        UUID sessionId = session.getId();
        List<ExamSessionStudentEntity> students = sessionStudentRepository.findBySessionIdOrderByAssignedAtAsc(sessionId);
        List<ExamSessionProctorEntity> proctors = sessionProctorRepository.findBySessionIdOrderByAssignedAtAsc(sessionId);
        List<ExamSessionPolicyVersionEntity> policyVersions = policyVersionRepository.findBySessionIdOrderByVersionNoDesc(sessionId);

        Set<UUID> userIds = new HashSet<>();
        students.forEach(s -> userIds.add(s.getStudentId()));
        proctors.forEach(p -> userIds.add(p.getUserId()));
        Map<UUID, UserEntity> userMap = new HashMap<>();
        if (!userIds.isEmpty()) {
            userRepository.findAllById(userIds).forEach(u -> userMap.put(u.getId(), u));
        }

        Map<UUID, ExamAttemptEntity> latestAttemptByStudent = new HashMap<>();
        for (ExamAttemptEntity a : attemptRepository.findBySessionIdOrderByCreatedAtDesc(sessionId)) {
            latestAttemptByStudent.putIfAbsent(a.getStudentId(), a);
        }

        List<SessionStudentView> studentViews = students.stream().map(s -> {
            UserEntity u = userMap.get(s.getStudentId());
            ExamAttemptEntity latest = latestAttemptByStudent.get(s.getStudentId());
            return new SessionStudentView(
                    s.getStudentId(),
                    u != null ? u.getUsername() : "—",
                    (u != null && u.getProfile() != null) ? u.getProfile().getFullName() : "—",
                    (u != null && u.getProfile() != null) ? u.getProfile().getStudentOrStaffCode() : null,
                    s.getAccessStatus(),
                    s.getAssignedVariantCode(),
                    s.getAssignedAt(),
                    latest != null ? latest.getId() : null,
                    latest != null ? latest.getStatus() : null
            );
        }).toList();

        List<SessionProctorView> proctorViews = proctors.stream().map(p -> {
            UserEntity u = userMap.get(p.getUserId());
            return new SessionProctorView(
                    p.getUserId(),
                    u != null ? u.getUsername() : "—",
                    (u != null && u.getProfile() != null) ? u.getProfile().getFullName() : "—",
                    p.getRoleType(),
                    p.isCanExtendTime(),
                    p.isCanPauseResume()
            );
        }).toList();

        List<SessionPolicyVersionView> policyViews = policyVersions.stream()
                .map(pv -> new SessionPolicyVersionView(
                        pv.getVersionNo(),
                        parseMap(pv.getPolicySnapshotJson()),
                        pv.getChangeReason(),
                        pv.getChangedBy(),
                        pv.getCreatedAt()
                ))
                .toList();

        return new SessionDetailResponse(toSummary(session), studentViews, proctorViews, policyViews);
    }

    @Transactional
    public SessionDetailResponse createSession(CreateSessionRequest req) {
        if (req.checkinOpenAt().isAfter(req.startsAt()) || !req.startsAt().isBefore(req.endsAt())) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Invalid session time window (checkin <= starts < ends)");
        }
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        if (sessionRepository.existsByCodeIgnoreCase(code)) {
            throw new AppException(ErrorCode.DUPLICATE_RESOURCE, "Session code already exists");
        }

        ExamVersionEntity examVer = examVersionRepository.findById(req.examVersionId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam version not found"));
        if (!"PUBLISHED".equals(examVer.getStatus())) {
            throw new AppException(ErrorCode.EXAM_VERSION_NOT_PUBLISHED, "Exam session must reference a PUBLISHED exam version");
        }

        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        examAccessGuard.enforceVersionUsable(actor, examVer);
        Instant now = Instant.now();

        ExamSessionEntity session = new ExamSessionEntity();
        session.setId(UUID.randomUUID());
        session.setClassId(req.classId());
        session.setExamVersionId(examVer.getId());
        session.setCode(code);
        session.setTitle(req.title().trim());
        session.setCheckinOpenAt(req.checkinOpenAt());
        session.setStartsAt(req.startsAt());
        session.setEndsAt(req.endsAt());
        session.setDurationMinutes(req.durationMinutes() != null ? req.durationMinutes() : examVer.getDurationMinutes());
        session.setGracePeriodSeconds(req.gracePeriodSeconds() != null ? req.gracePeriodSeconds() : 30);
        session.setMaxAttempts(req.maxAttempts() != null ? req.maxAttempts() : 1);
        session.setStatus("DRAFT");
        session.setActivePolicyVersionNo(1);
        session.setCreatedBy(actor.userId());
        session.setCreatedAt(now);
        session.setUpdatedAt(now);
        sessionRepository.save(session);

        // Snapshot initial policy into exam_session_policy_versions v1
        UUID effectivePolicyId = req.policyId() != null ? req.policyId() : examVer.getPolicyId();
        Map<String, Object> policySnapshot = buildPolicySnapshotMap(effectivePolicyId);
        ExamSessionPolicyVersionEntity pv = new ExamSessionPolicyVersionEntity();
        pv.setId(UUID.randomUUID());
        pv.setSessionId(session.getId());
        pv.setVersionNo(1);
        pv.setPolicySnapshotJson(writeJson(policySnapshot));
        pv.setChangeReason("Khởi tạo chính sách ca thi");
        pv.setChangedBy(actor.userId());
        pv.setCreatedAt(now);
        policyVersionRepository.save(pv);

        // Auto-assign creator as TEACHER proctor
        ExamSessionProctorEntity creatorProctor = new ExamSessionProctorEntity();
        creatorProctor.setId(UUID.randomUUID());
        creatorProctor.setSessionId(session.getId());
        creatorProctor.setUserId(actor.userId());
        creatorProctor.setRoleType("TEACHER");
        creatorProctor.setCanExtendTime(true);
        creatorProctor.setCanPauseResume(true);
        creatorProctor.setAssignedAt(now);
        sessionProctorRepository.save(creatorProctor);

        // Auto-enroll students from classId and/or explicit studentIds
        Set<UUID> toEnroll = new LinkedHashSet<>();
        if (req.classId() != null) {
            for (ClassStudentEntity cs : classStudentRepository.findByIdClassIdAndStatusOrderByEnrolledAtAsc(req.classId(), "ACTIVE")) {
                toEnroll.add(cs.getId().getStudentId());
            }
        }
        if (req.studentIds() != null) {
            toEnroll.addAll(req.studentIds());
        }
        if (!toEnroll.isEmpty()) {
            enrollStudentsInternal(session, new ArrayList<>(toEnroll), now);
        }

        auditService.record("SESSION_CREATE", "EXAM_SESSION", session.getId().toString(), null, null, Map.of(
                "code", session.getCode(),
                "examVersionId", examVer.getId().toString(),
                "enrolledStudents", toEnroll.size()
        ));
        return buildSessionDetail(session);
    }

    @Transactional
    public SessionDetailResponse assignStudents(UUID sessionId, AssignStudentsRequest req) {
        ExamSessionEntity session = findManagedSessionOrThrow(sessionId);
        Set<UUID> studentIds = new LinkedHashSet<>();
        if (req.classId() != null) {
            for (ClassStudentEntity cs : classStudentRepository.findByIdClassIdAndStatusOrderByEnrolledAtAsc(req.classId(), "ACTIVE")) {
                studentIds.add(cs.getId().getStudentId());
            }
        }
        if (req.studentIds() != null) {
            studentIds.addAll(req.studentIds());
        }
        enrollStudentsInternal(session, new ArrayList<>(studentIds), Instant.now());
        auditService.record("SESSION_ASSIGN_STUDENTS", "EXAM_SESSION", sessionId.toString(), null, null,
                Map.of("count", studentIds.size()));
        return buildSessionDetail(session);
    }

    @Transactional
    public void removeStudent(UUID sessionId, UUID studentId) {
        findManagedSessionOrThrow(sessionId);
        attemptRepository.lockEntry(sessionId, studentId);
        ExamSessionStudentEntity entity = sessionStudentRepository.findBySessionIdAndStudentId(sessionId, studentId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Student not enrolled in session"));
        String previousStatus = entity.getAccessStatus();
        entity.setAccessStatus("REMOVED");
        sessionStudentRepository.save(entity);
        auditService.record("SESSION_REMOVE_STUDENT", "EXAM_SESSION", sessionId.toString(), null,
                Map.of("studentId", studentId.toString(), "accessStatus", previousStatus),
                Map.of("studentId", studentId.toString(), "accessStatus", "REMOVED"));
    }

    @Transactional
    public SessionDetailResponse assignProctor(UUID sessionId, AssignProctorRequest req) {
        ExamSessionEntity session = findManagedSessionOrThrow(sessionId);
        if (!userRepository.existsById(req.userId())) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "User not found");
        }
        String roleType = req.roleType().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("TEACHER", "PROCTOR").contains(roleType)) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Invalid roleType");
        }
        Optional<ExamSessionProctorEntity> existing = sessionProctorRepository.findBySessionIdAndUserId(sessionId, req.userId());
        Map<String, Object> before = existing.map(ExamSessionService::assignmentSnapshot).orElse(null);
        ExamSessionProctorEntity entity = existing
                .orElseGet(() -> {
                    ExamSessionProctorEntity p = new ExamSessionProctorEntity();
                    p.setId(UUID.randomUUID());
                    p.setSessionId(sessionId);
                    p.setUserId(req.userId());
                    p.setAssignedAt(Instant.now());
                    return p;
                });
        entity.setRoleType(roleType);
        entity.setCanExtendTime(req.canExtendTime());
        entity.setCanPauseResume(req.canPauseResume());
        sessionProctorRepository.save(entity);
        auditService.record("SESSION_ASSIGN_PROCTOR", "EXAM_SESSION", sessionId.toString(), null,
                before, assignmentSnapshot(entity));
        return buildSessionDetail(session);
    }

    /** The role and both flags decide what this person may do in the session, so the audit log keeps all three. */
    private static Map<String, Object> assignmentSnapshot(ExamSessionProctorEntity assignment) {
        return Map.of(
                "userId", assignment.getUserId().toString(),
                "roleType", assignment.getRoleType(),
                "canExtendTime", assignment.isCanExtendTime(),
                "canPauseResume", assignment.isCanPauseResume());
    }

    @Transactional
    public SessionDetailResponse updatePolicy(UUID sessionId, UpdateSessionPolicyRequest req) {
        ExamSessionEntity session = findManagedSessionOrThrow(sessionId);
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();

        ExamSessionPolicyVersionEntity current = policyVersionRepository
                .findBySessionIdAndVersionNo(sessionId, session.getActivePolicyVersionNo())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Session policy version not found"));

        Map<String, Object> beforeMap = parseMap(current.getPolicySnapshotJson());
        Map<String, Object> afterMap = new LinkedHashMap<>(beforeMap);
        afterMap.putAll(req.policyPatch());

        int nextVersionNo = session.getActivePolicyVersionNo() + 1;
        Instant now = Instant.now();

        ExamSessionPolicyVersionEntity nextPv = new ExamSessionPolicyVersionEntity();
        nextPv.setId(UUID.randomUUID());
        nextPv.setSessionId(sessionId);
        nextPv.setVersionNo(nextVersionNo);
        nextPv.setPolicySnapshotJson(writeJson(afterMap));
        nextPv.setChangeReason(req.reason().trim());
        nextPv.setChangedBy(actor.userId());
        nextPv.setCreatedAt(now);
        policyVersionRepository.save(nextPv);

        session.setActivePolicyVersionNo(nextVersionNo);
        session.setUpdatedAt(now);
        sessionRepository.save(session);

        auditService.record("SESSION_POLICY_UPDATE", "EXAM_SESSION", sessionId.toString(), req.reason().trim(),
                beforeMap, afterMap);
        return buildSessionDetail(session);
    }

    @Transactional
    public SessionSummaryResponse transitionStatus(UUID sessionId, TransitionSessionRequest req) {
        sessionRepository.lockStatus(sessionId.toString());
        ExamSessionEntity session = findManagedSessionOrThrow(sessionId);
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();

        String fromStatus = session.getStatus();
        String target = req.targetStatus().trim().toUpperCase(Locale.ROOT);
        Set<String> allowed = SESSION_TRANSITIONS.getOrDefault(fromStatus, Set.of());
        if (!allowed.contains(target)) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION,
                    "Illegal ExamSession transition: " + fromStatus + " -> " + target);
        }

        if (("PAUSED".equals(target) || "CANCELLED".equals(target))
                && (req.reason() == null || req.reason().trim().length() < 5)) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Reason (min 5 chars) required for " + target);
        }

        if ("CANCELLED".equals(target)) {
            boolean hasSubmitted = attemptRepository.existsBySessionIdAndStatusIn(
                    sessionId, List.of("SUBMITTED", "AUTO_SUBMITTED")
            );
            if (hasSubmitted) {
                throw new AppException(ErrorCode.INVALID_STATE_TRANSITION, "Cannot cancel session with submitted attempts");
            }
        }

        Instant now = Instant.now();
        session.setStatus(target);
        session.setUpdatedAt(now);
        sessionRepository.save(session);

        // Cascade side-effects to running attempts & results
        if ("PAUSED".equals(target)) {
            attemptCommandService.pauseAllRunningForSession(sessionId);
        } else if ("LIVE".equals(target) && "PAUSED".equals(fromStatus)) {
            attemptCommandService.resumeAllPausedForSession(sessionId);
        } else if ("CLOSED".equals(target)) {
            attemptCommandService.autoSubmitForSessionClose(session, actor.userId());
            scoringService.publishIfAfterSessionClose(session);
        }

        auditService.record("SESSION_STATUS_" + target, "EXAM_SESSION", sessionId.toString(),
                req.reason() != null ? req.reason().trim() : null,
                Map.of("status", fromStatus),
                Map.of("status", target));

        return toSummary(session);
    }

    // =========================================================================
    // STUDENT PORTAL: LIST MY ENROLLED SESSIONS
    // =========================================================================

    @Transactional(readOnly = true)
    public List<StudentSessionItem> listMyStudentSessions() {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        List<ExamSessionStudentEntity> enrollments = sessionStudentRepository
                .findByStudentIdOrderByAssignedAtDesc(actor.userId())
                .stream()
                .filter(e -> !"REMOVED".equals(e.getAccessStatus()))
                .toList();

        if (enrollments.isEmpty()) return List.of();

        List<UUID> sessionIds = enrollments.stream().map(ExamSessionStudentEntity::getSessionId).toList();
        Map<UUID, ExamSessionEntity> sessionMap = new HashMap<>();
        sessionRepository.findAllById(sessionIds).forEach(s -> sessionMap.put(s.getId(), s));

        Set<UUID> evIds = new HashSet<>();
        sessionMap.values().forEach(s -> evIds.add(s.getExamVersionId()));
        Map<UUID, ExamVersionEntity> evMap = new HashMap<>();
        examVersionRepository.findAllById(evIds).forEach(ev -> evMap.put(ev.getId(), ev));

        List<StudentSessionItem> items = new ArrayList<>();
        for (ExamSessionStudentEntity enr : enrollments) {
            ExamSessionEntity s = sessionMap.get(enr.getSessionId());
            if (s == null || "DRAFT".equals(s.getStatus()) || "CANCELLED".equals(s.getStatus())) continue;
            ExamVersionEntity ev = evMap.get(s.getExamVersionId());
            List<ExamAttemptEntity> myAttempts = attemptRepository
                    .findBySessionIdAndStudentIdOrderByAttemptNoDesc(s.getId(), actor.userId());
            ExamAttemptEntity latest = myAttempts.isEmpty() ? null : myAttempts.get(0);
            Map<String, Object> activePolicy = policyVersionRepository
                    .findBySessionIdAndVersionNo(s.getId(), s.getActivePolicyVersionNo())
                    .map(pv -> parseMap(pv.getPolicySnapshotJson()))
                    .orElse(Map.of());
            boolean requireFace = Boolean.TRUE.equals(activePolicy.get("requireFaceVerification"));
            boolean requireLiveness = Boolean.TRUE.equals(activePolicy.get("requireLiveness"));

            items.add(new StudentSessionItem(
                    s.getId(),
                    s.getCode(),
                    s.getTitle(),
                    ev != null ? ev.getTitleSnapshot() : s.getTitle(),
                    s.getCheckinOpenAt(),
                    s.getStartsAt(),
                    s.getEndsAt(),
                    s.getDurationMinutes(),
                    s.getStatus(),
                    enr.getAccessStatus(),
                    enr.getAssignedVariantCode(),
                    requireFace,
                    requireLiveness,
                    latest != null ? latest.getId() : null,
                    latest != null ? latest.getStatus() : null,
                    latest != null ? latest.getSubmittedAt() : null,
                    myAttempts.stream().filter(CountedAttempts::isSubmitted).findFirst().map(ExamAttemptEntity::getId).orElse(null),
                    isAttemptAvailable(s, enr, myAttempts)
            ));
        }
        return items;
    }

    // =========================================================================
    // INTERNAL HELPERS
    // =========================================================================

    private static boolean isAttemptAvailable(ExamSessionEntity session, ExamSessionStudentEntity enrollment, List<ExamAttemptEntity> newestFirst) {
        if ("LOCKED".equals(enrollment.getAccessStatus())) return false;
        String latest = newestFirst.isEmpty() ? null : newestFirst.get(0).getStatus();
        if (latest != null && AttemptCommandService.IN_EXAM_STATES.contains(latest)) return true;
        if (Instant.now().isAfter(session.getEndsAt())) return false; // Nothing can be started any more.
        return latest != null && AttemptCommandService.ACTIVE_STATES.contains(latest)
                || CountedAttempts.used(newestFirst) < session.getMaxAttempts()
                || "RETAKE_GRANTED".equals(enrollment.getAccessStatus());
    }

    private void enrollStudentsInternal(ExamSessionEntity session, List<UUID> studentIds, Instant now) {
        List<String> variants = evqRepository
                .findByExamVersionIdOrderByVariantCodeAscDisplayOrderAsc(session.getExamVersionId())
                .stream()
                .map(q -> q.getVariantCode())
                .distinct()
                .toList();
        if (variants.isEmpty()) variants = List.of("M01");

        int existingCount = (int) sessionStudentRepository.countBySessionIdAndAccessStatusNot(session.getId(), "REMOVED");
        int idx = existingCount;
        for (UUID sid : studentIds) {
            if (!userRepository.existsById(sid)) continue;
            Optional<ExamSessionStudentEntity> existing = sessionStudentRepository.findBySessionIdAndStudentId(session.getId(), sid);
            if (existing.isPresent()) {
                ExamSessionStudentEntity e = existing.get();
                if ("REMOVED".equals(e.getAccessStatus())) {
                    e.setAccessStatus("ALLOWED");
                    sessionStudentRepository.save(e);
                }
                continue;
            }
            ExamSessionStudentEntity e = new ExamSessionStudentEntity();
            e.setId(UUID.randomUUID());
            e.setSessionId(session.getId());
            e.setStudentId(sid);
            e.setAccessStatus("ALLOWED");
            e.setAssignedVariantCode(variants.get(idx % variants.size()));
            e.setAssignedAt(now);
            sessionStudentRepository.save(e);
            idx++;
        }
    }

    private Map<String, Object> buildPolicySnapshotMap(UUID policyId) {
        ExamPolicyEntity p = policyId != null ? examPolicyRepository.findById(policyId).orElse(null) : null;
        Map<String, Object> map = new LinkedHashMap<>();
        if (p != null) {
            map.put("policyId", p.getId().toString());
            map.put("name", p.getName());
            map.put("allowBackNavigation", p.isAllowBackNavigation());
            map.put("allowReviewBeforeSubmit", p.isAllowReviewBeforeSubmit());
            map.put("requireFaceVerification", p.isRequireFaceVerification());
            map.put("requireLiveness", p.isRequireLiveness());
            map.put("enableContinuousAi", p.isEnableContinuousAi());
            map.put("aiCheckIntervalSeconds", p.getAiCheckIntervalSeconds());
            map.put("enableBrowserMonitoring", p.isEnableBrowserMonitoring());
            map.put("requireFullscreen", p.isRequireFullscreen());
            map.put("allowReconnectResume", p.isAllowReconnectResume());
            map.put("maxReconnectGraceSeconds", p.getMaxReconnectGraceSeconds());
            map.put("autoSubmitOnTimeout", p.isAutoSubmitOnTimeout());
            map.put("resultReleaseMode", p.getResultReleaseMode());
            map.put("captureEvidenceOnAlert", p.isCaptureEvidenceOnAlert());
        } else {
            map.put("name", "Mặc định");
            map.put("allowBackNavigation", true);
            map.put("allowReviewBeforeSubmit", true);
            map.put("requireFaceVerification", false);
            map.put("requireLiveness", false);
            map.put("enableContinuousAi", false);
            map.put("aiCheckIntervalSeconds", 45);
            map.put("enableBrowserMonitoring", true);
            map.put("requireFullscreen", false);
            map.put("allowReconnectResume", true);
            map.put("maxReconnectGraceSeconds", 300);
            map.put("autoSubmitOnTimeout", true);
            map.put("resultReleaseMode", "MANUAL_PUBLISH");
            map.put("captureEvidenceOnAlert", false);
        }
        return map;
    }

    private SessionSummaryResponse toSummary(ExamSessionEntity s) {
        ExamVersionEntity ev = examVersionRepository.findById(s.getExamVersionId()).orElse(null);
        long studentCount = sessionStudentRepository.countBySessionIdAndAccessStatusNot(s.getId(), "REMOVED");
        return new SessionSummaryResponse(
                s.getId(),
                s.getClassId(),
                s.getExamVersionId(),
                ev != null ? ev.getTitleSnapshot() : "—",
                ev != null ? ev.getVersionNo() : 1,
                s.getCode(),
                s.getTitle(),
                s.getCheckinOpenAt(),
                s.getStartsAt(),
                s.getEndsAt(),
                s.getDurationMinutes(),
                s.getGracePeriodSeconds(),
                s.getMaxAttempts(),
                s.getStatus(),
                s.getActivePolicyVersionNo(),
                studentCount,
                s.getCreatedBy(),
                s.getCreatedAt()
        );
    }

    private ExamSessionEntity findManagedSessionOrThrow(UUID id) {
        ExamSessionEntity session = findSessionOrThrow(id);
        sessionAccessGuard.enforceManage(SecurityUtils.requirePrincipal(), id);
        return session;
    }

    private ExamSessionEntity findSessionOrThrow(UUID id) {
        return sessionRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam session not found"));
    }

    private Map<String, Object> parseMap(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private String writeJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private static String trimToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }
}
