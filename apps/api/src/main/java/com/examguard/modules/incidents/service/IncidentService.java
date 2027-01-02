package com.examguard.modules.incidents.service;

import com.examguard.common.dto.PageResponse;
import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.modules.attempts.repository.ExamAttemptRepository;
import com.examguard.modules.audit.service.AuditService;
import com.examguard.modules.incidents.dto.IncidentDtos.*;
import com.examguard.modules.incidents.entity.*;
import com.examguard.modules.incidents.repository.*;
import com.examguard.modules.notifications.service.NotificationService;
import com.examguard.modules.proctoring.service.EvidenceService;
import com.examguard.modules.sessions.entity.ExamSessionEntity;
import com.examguard.modules.sessions.entity.ExamSessionProctorEntity;
import com.examguard.modules.sessions.repository.ExamSessionProctorRepository;
import com.examguard.modules.sessions.repository.ExamSessionRepository;
import com.examguard.modules.users.entity.UserEntity;
import com.examguard.modules.users.repository.UserRepository;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.SecurityUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Service
public class IncidentService {

    private static final Set<String> VALID_SEVERITIES = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");

    // Master Spec v2 §5.L — Strict Incident Lifecycle State Machine
    private static final Map<String, Set<String>> INCIDENT_TRANSITIONS = Map.of(
            "OPEN", Set.of("ACKNOWLEDGED", "IN_PROGRESS", "WAITING_STUDENT", "WAITING_TEACHER", "WAITING_SYSTEM", "RESOLVED"),
            "ACKNOWLEDGED", Set.of("IN_PROGRESS", "WAITING_STUDENT", "WAITING_TEACHER", "WAITING_SYSTEM", "RESOLVED"),
            "IN_PROGRESS", Set.of("WAITING_STUDENT", "WAITING_TEACHER", "WAITING_SYSTEM", "RESOLVED"),
            "WAITING_STUDENT", Set.of("IN_PROGRESS", "RESOLVED"),
            "WAITING_TEACHER", Set.of("IN_PROGRESS", "RESOLVED"),
            "WAITING_SYSTEM", Set.of("IN_PROGRESS", "RESOLVED"),
            "RESOLVED", Set.of("CLOSED", "IN_PROGRESS"),
            "CLOSED", Set.of("REOPENED"),
            "REOPENED", Set.of("IN_PROGRESS", "WAITING_STUDENT", "WAITING_TEACHER", "WAITING_SYSTEM", "RESOLVED")
    );

    private final ExamIncidentRepository incidentRepository;
    private final IncidentEventRepository eventRepository;
    private final IncidentAssignmentRepository assignmentRepository;
    private final IncidentActionRepository actionRepository;
    private final RecoveryActionRepository recoveryActionRepository;
    private final ExamSessionRepository sessionRepository;
    private final ExamAttemptRepository attemptRepository;
    private final ExamSessionProctorRepository sessionProctorRepository;
    private final UserRepository userRepository;
    private final EvidenceService evidenceService;
    private final NotificationService notificationService;
    private final AuditService auditService;
    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper objectMapper;

    public IncidentService(
            ExamIncidentRepository incidentRepository,
            IncidentEventRepository eventRepository,
            IncidentAssignmentRepository assignmentRepository,
            IncidentActionRepository actionRepository,
            RecoveryActionRepository recoveryActionRepository,
            ExamSessionRepository sessionRepository,
            ExamAttemptRepository attemptRepository,
            ExamSessionProctorRepository sessionProctorRepository,
            UserRepository userRepository,
            EvidenceService evidenceService,
            NotificationService notificationService,
            AuditService auditService,
            SimpMessagingTemplate messagingTemplate,
            ObjectMapper objectMapper
    ) {
        this.incidentRepository = incidentRepository;
        this.eventRepository = eventRepository;
        this.assignmentRepository = assignmentRepository;
        this.actionRepository = actionRepository;
        this.recoveryActionRepository = recoveryActionRepository;
        this.sessionRepository = sessionRepository;
        this.attemptRepository = attemptRepository;
        this.sessionProctorRepository = sessionProctorRepository;
        this.userRepository = userRepository;
        this.evidenceService = evidenceService;
        this.notificationService = notificationService;
        this.auditService = auditService;
        this.messagingTemplate = messagingTemplate;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public PageResponse<IncidentSummaryView> searchIncidents(UUID sessionId, String status, String severity, int page, int size) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);

        Set<UUID> allowedSessionIds = null;
        if (!actor.hasRole("ADMIN")) {
            allowedSessionIds = new HashSet<>();
            for (ExamSessionProctorEntity p : sessionProctorRepository.findByUserIdOrderByAssignedAtDesc(actor.userId())) {
                allowedSessionIds.add(p.getSessionId());
            }
            if (sessionId != null) {
                evidenceService.enforceSessionMonitorScope(actor, sessionId);
                allowedSessionIds.add(sessionId);
            }
            if (allowedSessionIds.isEmpty()) {
                return new PageResponse<>(List.of(), safePage, safeSize, 0, 0);
            }
        }

        final Set<UUID> scopeIds = allowedSessionIds;
        String cleanStatus = (status != null && !status.isBlank()) ? status.trim().toUpperCase(Locale.ROOT) : null;
        String cleanSev = (severity != null && !severity.isBlank()) ? severity.trim().toUpperCase(Locale.ROOT) : null;

        Specification<ExamIncidentEntity> spec = (root, query, cb) -> {
            List<Predicate> preds = new ArrayList<>();
            if (scopeIds != null) {
                preds.add(root.get("sessionId").in(scopeIds));
            }
            if (sessionId != null) {
                preds.add(cb.equal(root.get("sessionId"), sessionId));
            }
            if (cleanStatus != null) {
                preds.add(cb.equal(root.get("status"), cleanStatus));
            }
            if (cleanSev != null) {
                preds.add(cb.equal(root.get("severity"), cleanSev));
            }
            return cb.and(preds.toArray(Predicate[]::new));
        };

        var res = incidentRepository.findAll(spec, PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "openedAt")));
        return PageResponse.from(res, this::toSummary);
    }

    @Transactional(readOnly = true)
    public IncidentDetailView getIncidentDetail(UUID incidentId) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamIncidentEntity incident = findIncidentOrThrow(incidentId);
        evidenceService.enforceSessionMonitorScope(actor, incident.getSessionId());
        return toDetail(incident);
    }

    @Transactional
    public IncidentDetailView createIncident(CreateIncidentRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        evidenceService.enforceSessionMonitorScope(actor, req.sessionId());
        String sev = req.severity().trim().toUpperCase(Locale.ROOT);
        if (!VALID_SEVERITIES.contains(sev)) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Invalid incident severity");
        }
        if (req.attemptId() != null && attemptRepository.findById(req.attemptId())
                .filter(a -> a.getSessionId().equals(req.sessionId()))
                .filter(a -> req.studentId() == null || a.getStudentId().equals(req.studentId()))
                .isEmpty()) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found in this exam session");
        }
        ExamIncidentEntity created = createIncidentInternal(
                req.sessionId(), req.attemptId(), req.studentId(),
                req.incidentType().trim().toUpperCase(Locale.ROOT), sev,
                req.summary().trim(), req.description(), actor.userId()
        );
        return toDetail(created);
    }

    @Transactional
    public ExamIncidentEntity openSystemIncident(
            UUID sessionId,
            UUID attemptId,
            UUID studentId,
            String incidentType,
            String severity,
            String summary,
            String description,
            UUID reporterId
    ) {
        String sev = VALID_SEVERITIES.contains(severity) ? severity : "MEDIUM";
        return createIncidentInternal(sessionId, attemptId, studentId, incidentType, sev, summary, description, reporterId);
    }

    private ExamIncidentEntity createIncidentInternal(
            UUID sessionId,
            UUID attemptId,
            UUID studentId,
            String incidentType,
            String severity,
            String summary,
            String description,
            UUID reportedBy
    ) {
        Instant now = Instant.now();
        ExamIncidentEntity entity = new ExamIncidentEntity();
        entity.setId(UUID.randomUUID());
        entity.setSessionId(sessionId);
        entity.setAttemptId(attemptId);
        entity.setStudentId(studentId);
        entity.setIncidentType(incidentType);
        entity.setSeverity(severity);
        entity.setStatus("OPEN");
        entity.setSummary(summary);
        entity.setDescription(description);
        entity.setReportedBy(reportedBy);
        entity.setOpenedAt(now);
        entity.setUpdatedAt(now);
        incidentRepository.save(entity);

        appendEvent(entity.getId(), "INCIDENT_OPENED", summary, null, reportedBy, now);
        auditService.record("INCIDENT_OPEN", "EXAM_INCIDENT", entity.getId().toString(), summary, null, Map.of(
                "sessionId", sessionId.toString(),
                "incidentType", incidentType,
                "severity", severity,
                "status", "OPEN"
        ));
        broadcastIncidentUpdate(entity);
        return entity;
    }

    @Transactional
    public IncidentDetailView assignIncident(UUID incidentId, AssignIncidentRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamIncidentEntity incident = findIncidentOrThrow(incidentId);
        evidenceService.enforceSessionMonitorScope(actor, incident.getSessionId());
        if (!userRepository.existsById(req.assigneeId())) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Assignee user not found");
        }

        Instant now = Instant.now();
        for (IncidentAssignmentEntity active : assignmentRepository.findByIncidentIdAndUnassignedAtIsNull(incidentId)) {
            active.setUnassignedAt(now);
            assignmentRepository.save(active);
        }

        IncidentAssignmentEntity assignment = new IncidentAssignmentEntity();
        assignment.setId(UUID.randomUUID());
        assignment.setIncidentId(incidentId);
        assignment.setAssigneeId(req.assigneeId());
        assignment.setAssignedBy(actor.userId());
        assignment.setAssignedAt(now);
        assignmentRepository.save(assignment);

        String note = (req.note() != null && !req.note().isBlank()) ? req.note().trim() : "Phân công xử lý sự cố";
        appendEvent(incidentId, "INCIDENT_ASSIGNED", note, null, actor.userId(), now);
        recordIncidentAction(incidentId, "ASSIGN", note, actor.userId(), now);

        auditService.record("INCIDENT_ASSIGN", "EXAM_INCIDENT", incidentId.toString(), note, null, Map.of(
                "assigneeId", req.assigneeId().toString()
        ));

        notificationService.sendInApp(
                req.assigneeId(),
                "INCIDENT_ASSIGNED",
                "Bạn được phân công xử lý sự cố phòng thi",
                incident.getSummary(),
                "/teacher/incidents",
                true
        );

        broadcastIncidentUpdate(incident);
        return toDetail(incident);
    }

    @Transactional
    public IncidentDetailView transitionIncident(UUID incidentId, TransitionIncidentRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamIncidentEntity incident = findIncidentOrThrow(incidentId);
        evidenceService.enforceSessionMonitorScope(actor, incident.getSessionId());

        String fromStatus = incident.getStatus();
        String target = req.targetStatus().trim().toUpperCase(Locale.ROOT);
        Set<String> allowed = INCIDENT_TRANSITIONS.getOrDefault(fromStatus, Set.of());
        if (!allowed.contains(target)) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION,
                    "Illegal incident transition: " + fromStatus + " -> " + target);
        }

        Instant now = Instant.now();
        String note = req.note().trim();
        incident.setStatus(target);
        incident.setUpdatedAt(now);
        if ("RESOLVED".equals(target)) {
            incident.setResolvedAt(now);
            incident.setResolutionSummary(note);
        } else if ("CLOSED".equals(target)) {
            incident.setClosedAt(now);
            incident.setClosedBy(actor.userId());
            if (incident.getResolutionSummary() == null || incident.getResolutionSummary().isBlank()) {
                incident.setResolutionSummary(note);
            }
        }
        incidentRepository.save(incident);

        appendEvent(incidentId, "STATUS_" + target, note, null, actor.userId(), now);
        recordIncidentAction(incidentId, "TRANSITION_" + target, note, actor.userId(), now);

        auditService.record("INCIDENT_" + target, "EXAM_INCIDENT", incidentId.toString(), note,
                Map.of("status", fromStatus),
                Map.of("status", target));

        broadcastIncidentUpdate(incident);
        return toDetail(incident);
    }

    @Transactional
    public IncidentDetailView addNote(UUID incidentId, AddIncidentNoteRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamIncidentEntity incident = findIncidentOrThrow(incidentId);
        evidenceService.enforceSessionMonitorScope(actor, incident.getSessionId());

        Instant now = Instant.now();
        appendEvent(incidentId, "NOTE", req.note().trim(), req.evidenceAssetId(), actor.userId(), now);
        incident.setUpdatedAt(now);
        incidentRepository.save(incident);
        return toDetail(incident);
    }

    @Transactional
    public RecoveryActionEntity recordRecoveryAction(
            UUID incidentId,
            UUID attemptId,
            String recoveryType,
            String outcome,
            Map<String, Object> details,
            UUID actorId
    ) {
        Instant now = Instant.now();
        RecoveryActionEntity rec = new RecoveryActionEntity();
        rec.setId(UUID.randomUUID());
        rec.setIncidentId(incidentId);
        rec.setAttemptId(attemptId);
        rec.setRecoveryType(recoveryType);
        rec.setOutcome(outcome);
        rec.setDetailsJson(writeJson(details));
        rec.setActorId(actorId);
        rec.setCreatedAt(now);
        recoveryActionRepository.save(rec);

        if (incidentId != null) {
            String reason = details != null ? String.valueOf(details.getOrDefault("reason", "")) : "";
            appendEvent(incidentId, "RECOVERY_" + recoveryType,
                    "SUCCESS".equals(outcome) ? reason : ("Không thành công. " + reason).trim(), null, actorId, now);
            recordIncidentAction(incidentId, "RECOVERY_" + recoveryType, reason, actorId, now);
        }
        return rec;
    }

    private void appendEvent(UUID incidentId, String eventType, String note, UUID evidenceId, UUID actorId, Instant now) {
        IncidentEventEntity ev = new IncidentEventEntity();
        ev.setId(UUID.randomUUID());
        ev.setIncidentId(incidentId);
        ev.setEventType(eventType);
        ev.setNote(note);
        ev.setEvidenceAssetId(evidenceId);
        ev.setActorId(actorId);
        ev.setCreatedAt(now);
        eventRepository.save(ev);
    }

    private void recordIncidentAction(UUID incidentId, String code, String note, UUID actorId, Instant now) {
        if (actorId == null) return;
        IncidentActionEntity act = new IncidentActionEntity();
        act.setId(UUID.randomUUID());
        act.setIncidentId(incidentId);
        act.setActionCode(code);
        act.setNote(note != null && note.length() > 500 ? note.substring(0, 500) : note);
        act.setActorId(actorId);
        act.setCreatedAt(now);
        actionRepository.save(act);
    }

    private void broadcastIncidentUpdate(ExamIncidentEntity inc) {
        try {
            messagingTemplate.convertAndSend("/topic/sessions/" + inc.getSessionId() + "/incidents", toSummary(inc));
        } catch (Exception ignored) {
        }
    }

    private IncidentSummaryView toSummary(ExamIncidentEntity inc) {
        ExamSessionEntity sess = sessionRepository.findById(inc.getSessionId()).orElse(null);
        String studentName = inc.getStudentId() != null ? resolveName(inc.getStudentId()) : null;
        List<IncidentAssignmentEntity> activeAss = assignmentRepository.findByIncidentIdAndUnassignedAtIsNull(inc.getId());
        UUID assigneeId = activeAss.isEmpty() ? null : activeAss.get(0).getAssigneeId();
        String assigneeName = assigneeId != null ? resolveName(assigneeId) : null;

        return new IncidentSummaryView(
                inc.getId(),
                inc.getSessionId(),
                sess != null ? sess.getCode() : "—",
                inc.getAttemptId(),
                inc.getStudentId(),
                studentName,
                inc.getIncidentType(),
                inc.getSeverity(),
                inc.getStatus(),
                inc.getSummary(),
                assigneeId,
                assigneeName,
                inc.getOpenedAt(),
                inc.getResolvedAt(),
                inc.getClosedAt(),
                inc.getUpdatedAt()
        );
    }

    private IncidentDetailView toDetail(ExamIncidentEntity inc) {
        List<IncidentEventView> events = eventRepository.findByIncidentIdOrderByCreatedAtAsc(inc.getId()).stream()
                .map(e -> new IncidentEventView(
                        e.getId(), e.getEventType(), e.getNote(), e.getEvidenceAssetId(),
                        e.getActorId(), e.getActorId() != null ? resolveName(e.getActorId()) : "Hệ thống", e.getCreatedAt()
                ))
                .toList();

        List<IncidentAssignmentView> assignments = assignmentRepository.findByIncidentIdOrderByAssignedAtDesc(inc.getId()).stream()
                .map(a -> new IncidentAssignmentView(
                        a.getId(), a.getAssigneeId(), resolveName(a.getAssigneeId()),
                        a.getAssignedBy(), a.getAssignedAt(), a.getUnassignedAt()
                ))
                .toList();

        List<RecoveryActionView> recoveries = recoveryActionRepository.findByIncidentIdOrderByCreatedAtDesc(inc.getId()).stream()
                .map(r -> new RecoveryActionView(
                        r.getId(), r.getIncidentId(), r.getAttemptId(), r.getRecoveryType(),
                        r.getOutcome(), parseMap(r.getDetailsJson()),
                        r.getActorId(), r.getActorId() != null ? resolveName(r.getActorId()) : "Hệ thống", r.getCreatedAt()
                ))
                .toList();

        return new IncidentDetailView(toSummary(inc), inc.getDescription(), inc.getResolutionSummary(), events, assignments, recoveries);
    }

    private ExamIncidentEntity findIncidentOrThrow(UUID id) {
        return incidentRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Incident not found"));
    }

    private String resolveName(UUID userId) {
        return userRepository.findById(userId)
                .map(u -> (u.getProfile() != null && u.getProfile().getFullName() != null)
                        ? u.getProfile().getFullName()
                        : u.getUsername())
                .orElse("—");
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

