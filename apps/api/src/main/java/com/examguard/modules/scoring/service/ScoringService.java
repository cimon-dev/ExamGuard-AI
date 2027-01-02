package com.examguard.modules.scoring.service;

import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.modules.audit.service.AuditService;
import com.examguard.modules.attempts.entity.AttemptQuestionEntity;
import com.examguard.modules.attempts.entity.ExamAttemptEntity;
import com.examguard.modules.attempts.entity.StudentAnswerEntity;
import com.examguard.modules.attempts.service.CountedAttempts;
import com.examguard.modules.attempts.repository.AttemptQuestionRepository;
import com.examguard.modules.attempts.repository.ExamAttemptRepository;
import com.examguard.modules.attempts.repository.StudentAnswerRepository;
import com.examguard.modules.exams.entity.ExamQuestionOptionEntity;
import com.examguard.modules.exams.entity.ExamVersionEntity;
import com.examguard.modules.exams.entity.ExamVersionQuestionEntity;
import com.examguard.modules.exams.repository.ExamQuestionOptionRepository;
import com.examguard.modules.exams.repository.ExamVersionQuestionRepository;
import com.examguard.modules.exams.repository.ExamVersionRepository;
import com.examguard.modules.scoring.dto.ScoringDtos.*;
import com.examguard.modules.scoring.entity.ExamResultDetailEntity;
import com.examguard.modules.scoring.entity.ExamResultEntity;
import com.examguard.modules.scoring.entity.ResultRevisionEntity;
import com.examguard.modules.scoring.entity.SessionGradingAdjustmentEntity;
import com.examguard.modules.scoring.repository.ExamResultDetailRepository;
import com.examguard.modules.scoring.repository.ExamResultRepository;
import com.examguard.modules.scoring.repository.ResultRevisionRepository;
import com.examguard.modules.scoring.repository.SessionGradingAdjustmentRepository;
import com.examguard.modules.sessions.entity.ExamSessionEntity;
import com.examguard.modules.sessions.entity.ExamSessionPolicyVersionEntity;
import com.examguard.modules.sessions.repository.ExamSessionPolicyVersionRepository;
import com.examguard.modules.sessions.repository.ExamSessionRepository;
import com.examguard.modules.sessions.service.SessionAccessGuard;
import com.examguard.modules.users.entity.UserEntity;
import com.examguard.modules.users.repository.UserRepository;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.SecurityUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;

@Service
public class ScoringService {

    private static final Set<String> VALID_ADJUSTMENTS = Set.of("EXCLUDE_QUESTION", "AWARD_ALL", "MULTI_CORRECT");
    private static final Set<String> SUBMITTED_STATES = Set.of("SUBMITTED", "AUTO_SUBMITTED");
    private static final BigDecimal ZERO_POINTS = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    /** A teacher's correction of one faulty question, valid for the whole session. */
    private record Adjustment(String type, UUID sourceQuestionId, Set<UUID> acceptedSourceOptionIds) {}

    private final ExamResultRepository resultRepository;
    private final ExamResultDetailRepository detailRepository;
    private final ResultRevisionRepository revisionRepository;
    private final SessionGradingAdjustmentRepository adjustmentRepository;
    private final ExamAttemptRepository attemptRepository;
    private final AttemptQuestionRepository attemptQuestionRepository;
    private final StudentAnswerRepository studentAnswerRepository;
    private final ExamSessionRepository sessionRepository;
    private final ExamSessionPolicyVersionRepository sessionPolicyRepository;
    private final ExamVersionRepository examVersionRepository;
    private final ExamVersionQuestionRepository evqRepository;
    private final ExamQuestionOptionRepository eqoRepository;
    private final UserRepository userRepository;
    private final SessionAccessGuard sessionAccessGuard;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    public ScoringService(
            ExamResultRepository resultRepository,
            ExamResultDetailRepository detailRepository,
            ResultRevisionRepository revisionRepository,
            SessionGradingAdjustmentRepository adjustmentRepository,
            ExamAttemptRepository attemptRepository,
            AttemptQuestionRepository attemptQuestionRepository,
            StudentAnswerRepository studentAnswerRepository,
            ExamSessionRepository sessionRepository,
            ExamSessionPolicyVersionRepository sessionPolicyRepository,
            ExamVersionRepository examVersionRepository,
            ExamVersionQuestionRepository evqRepository,
            ExamQuestionOptionRepository eqoRepository,
            UserRepository userRepository,
            SessionAccessGuard sessionAccessGuard,
            AuditService auditService,
            ObjectMapper objectMapper
    ) {
        this.resultRepository = resultRepository;
        this.detailRepository = detailRepository;
        this.revisionRepository = revisionRepository;
        this.adjustmentRepository = adjustmentRepository;
        this.attemptRepository = attemptRepository;
        this.attemptQuestionRepository = attemptQuestionRepository;
        this.studentAnswerRepository = studentAnswerRepository;
        this.sessionRepository = sessionRepository;
        this.sessionPolicyRepository = sessionPolicyRepository;
        this.examVersionRepository = examVersionRepository;
        this.evqRepository = evqRepository;
        this.eqoRepository = eqoRepository;
        this.userRepository = userRepository;
        this.sessionAccessGuard = sessionAccessGuard;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
    }

    /**
     * Grades an attempt that has just been submitted. Must be called exactly once per submission,
     * right after the attempt moves to SUBMITTED/AUTO_SUBMITTED and while its row is locked.
     * If the attempt was graded before (it was reopened), the same result row is re-graded and
     * the change is kept as a new revision.
     */
    @Transactional
    public ExamResultEntity scoreAttempt(ExamAttemptEntity attempt) {
        adjustmentRepository.lockGradingShared(attempt.getSessionId().toString());
        ExamVersionEntity examVer = examVersionRepository.findById(attempt.getExamVersionId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam version not found"));
        ExamSessionEntity session = sessionRepository.findById(attempt.getSessionId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam session not found"));

        Optional<ExamResultEntity> previous = resultRepository.findByAttemptId(attempt.getId());
        ExamResultEntity result = previous.orElseGet(() -> newResult(attempt));
        BigDecimal previousScore = previous.map(ExamResultEntity::getFinalScore).orElse(null);

        List<ExamResultDetailEntity> details = gradeAnswers(attempt, result.getId());
        BigDecimal rawScore = sumPoints(details, ExamResultDetailEntity::getEarnedPoints);
        applySessionAdjustments(session, attempt, details);

        Instant now = Instant.now();
        boolean publish = isReleasedOnScoring(session);
        result.setRawScore(rawScore);
        applyTotals(result, details, examVer);
        result.setPublished(publish);
        result.setPublishedAt(publish ? now : null);
        result.setScoredAt(now);
        if (previousScore != null) {
            result.setCurrentRevisionNo(result.getCurrentRevisionNo() + 1);
        }
        resultRepository.save(result);
        detailRepository.saveAll(details);

        if (previousScore != null) {
            UUID actorId = SecurityUtils.currentPrincipalOptional().map(ExamGuardPrincipal::userId).orElse(null);
            saveRevision(result, previousScore, "RESUBMISSION", "Chấm lại sau khi bài thi được mở lại và nộp lại",
                    Map.of("submissionType", String.valueOf(attempt.getSubmissionType())), actorId, now);
        }
        return result;
    }

    /**
     * Hides an already published score while the attempt is open for editing again. The receipt shows
     * which answers were right, so leaving it visible would hand the student the answer key.
     */
    @Transactional
    public boolean withdrawPublishedResult(UUID attemptId) {
        return resultRepository.findByAttemptId(attemptId)
                .filter(ExamResultEntity::isPublished)
                .map(result -> {
                    result.setPublished(false);
                    result.setPublishedAt(null);
                    resultRepository.save(result);
                    return true;
                })
                .orElse(false);
    }

    private static ExamResultEntity newResult(ExamAttemptEntity attempt) {
        ExamResultEntity result = new ExamResultEntity();
        result.setId(UUID.randomUUID());
        result.setAttemptId(attempt.getId());
        result.setSessionId(attempt.getSessionId());
        result.setExamVersionId(attempt.getExamVersionId());
        result.setStudentId(attempt.getStudentId());
        result.setCurrentRevisionNo(1);
        return result;
    }

    /** Grades every question against the frozen answer key, reusing existing detail rows on re-grading. */
    private List<ExamResultDetailEntity> gradeAnswers(ExamAttemptEntity attempt, UUID resultId) {
        List<UUID> evqIds = attemptQuestionRepository.findByAttemptIdOrderByDisplayOrderAsc(attempt.getId()).stream()
                .map(AttemptQuestionEntity::getExamVersionQuestionId)
                .toList();
        Map<UUID, ExamVersionQuestionEntity> evqMap = new HashMap<>();
        evqRepository.findAllById(evqIds).forEach(q -> evqMap.put(q.getId(), q));

        Map<UUID, Set<UUID>> correctOptionsByEvq = new HashMap<>();
        if (!evqIds.isEmpty()) {
            for (ExamQuestionOptionEntity opt : eqoRepository.findByExamVersionQuestionIdInOrderByDisplayOrderAsc(evqIds)) {
                if (opt.isCorrect()) {
                    correctOptionsByEvq.computeIfAbsent(opt.getExamVersionQuestionId(), k -> new HashSet<>()).add(opt.getId());
                }
            }
        }

        Map<UUID, String> selectedJsonByEvq = new HashMap<>();
        for (StudentAnswerEntity ans : studentAnswerRepository.findByAttemptId(attempt.getId())) {
            selectedJsonByEvq.put(ans.getExamVersionQuestionId(), ans.getSelectedOptionIdsJson());
        }
        Map<UUID, ExamResultDetailEntity> existingByEvq = new HashMap<>();
        detailRepository.findByResultId(resultId).forEach(d -> existingByEvq.put(d.getExamVersionQuestionId(), d));

        List<ExamResultDetailEntity> details = new ArrayList<>();
        for (UUID evqId : evqIds) {
            ExamVersionQuestionEntity evq = evqMap.get(evqId);
            if (evq == null) continue;
            String selectedJson = selectedJsonByEvq.getOrDefault(evqId, "[]");
            Set<UUID> selected = new HashSet<>(parseUuidList(selectedJson));
            Set<UUID> correct = correctOptionsByEvq.getOrDefault(evqId, Set.of());
            boolean isCorrect = !correct.isEmpty() && selected.equals(correct);
            BigDecimal points = evq.getPoints().setScale(2, RoundingMode.HALF_UP);

            ExamResultDetailEntity detail = existingByEvq.getOrDefault(evqId, new ExamResultDetailEntity());
            if (detail.getId() == null) {
                detail.setId(UUID.randomUUID());
                detail.setResultId(resultId);
                detail.setExamVersionQuestionId(evqId);
            }
            detail.setSelectedOptionIdsJson(selectedJson);
            detail.setCorrect(isCorrect);
            detail.setEarnedPoints(isCorrect ? points : ZERO_POINTS);
            detail.setMaxPoints(points);
            detail.setGradingNote(null);
            details.add(detail);
        }
        return details;
    }

    /** Re-applies every faulty-question correction already made for this session, oldest first. */
    private void applySessionAdjustments(ExamSessionEntity session, ExamAttemptEntity attempt, List<ExamResultDetailEntity> details) {
        if (!session.getExamVersionId().equals(attempt.getExamVersionId())) {
            return; // Corrections target the session's own exam version, not a reissued paper.
        }
        for (SessionGradingAdjustmentEntity a : adjustmentRepository.findBySessionIdOrderByCreatedAtAsc(session.getId())) {
            applyAdjustment(new Adjustment(a.getAdjustmentType(), a.getSourceQuestionId(),
                    Set.copyOf(parseUuidList(a.getAcceptedSourceOptionIdsJson()))), details);
        }
    }

    /** @return true when at least one graded question was affected. */
    private boolean applyAdjustment(Adjustment adjustment, List<ExamResultDetailEntity> details) {
        List<UUID> evqIds = details.stream().map(ExamResultDetailEntity::getExamVersionQuestionId).toList();
        Set<UUID> targetEvqIds = new HashSet<>();
        for (ExamVersionQuestionEntity q : evqRepository.findAllById(evqIds)) {
            if (q.getSourceQuestionId().equals(adjustment.sourceQuestionId())) {
                targetEvqIds.add(q.getId());
            }
        }
        if (targetEvqIds.isEmpty()) {
            return false;
        }
        Map<UUID, UUID> sourceOptionById = new HashMap<>();
        if ("MULTI_CORRECT".equals(adjustment.type())) {
            eqoRepository.findByExamVersionQuestionIdInOrderByDisplayOrderAsc(new ArrayList<>(targetEvqIds))
                    .forEach(opt -> sourceOptionById.put(opt.getId(), opt.getSourceOptionId()));
        }
        for (ExamResultDetailEntity d : details) {
            if (!targetEvqIds.contains(d.getExamVersionQuestionId())) continue;
            switch (adjustment.type()) {
                case "EXCLUDE_QUESTION" -> {
                    d.setCorrect(false);
                    d.setEarnedPoints(ZERO_POINTS);
                    d.setMaxPoints(ZERO_POINTS);
                    d.setGradingNote("Loại câu hỏi lỗi");
                }
                case "AWARD_ALL" -> {
                    d.setCorrect(true);
                    d.setEarnedPoints(d.getMaxPoints());
                    d.setGradingNote("Cộng điểm toàn ca");
                }
                case "MULTI_CORRECT" -> {
                    List<UUID> selected = parseUuidList(d.getSelectedOptionIdsJson());
                    boolean accepted = !selected.isEmpty() && selected.stream()
                            .map(sourceOptionById::get)
                            .allMatch(adjustment.acceptedSourceOptionIds()::contains);
                    d.setCorrect(accepted);
                    d.setEarnedPoints(accepted ? d.getMaxPoints() : ZERO_POINTS);
                    d.setGradingNote("Chấp nhận nhiều đáp án đúng");
                }
                default -> throw new IllegalStateException("Unsupported adjustment " + adjustment.type());
            }
        }
        return true;
    }

    private static BigDecimal sumPoints(List<ExamResultDetailEntity> details, Function<ExamResultDetailEntity, BigDecimal> points) {
        return details.stream().map(points).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }

    private static void applyTotals(ExamResultEntity result, List<ExamResultDetailEntity> details, ExamVersionEntity examVer) {
        result.setFinalScore(sumPoints(details, ExamResultDetailEntity::getEarnedPoints));
        result.setMaxScore(sumPoints(details, ExamResultDetailEntity::getMaxPoints));
        result.setPassed(result.getFinalScore().compareTo(examVer.getPassingScore()) >= 0);
    }

    private void saveRevision(
            ExamResultEntity result,
            BigDecimal previousScore,
            String type,
            String reason,
            Map<String, Object> details,
            UUID actorId,
            Instant now
    ) {
        ResultRevisionEntity rev = new ResultRevisionEntity();
        rev.setId(UUID.randomUUID());
        rev.setResultId(result.getId());
        rev.setRevisionNo(result.getCurrentRevisionNo());
        rev.setPreviousScore(previousScore);
        rev.setNewScore(result.getFinalScore());
        rev.setAdjustmentType(type);
        rev.setReason(reason);
        rev.setDetailsJson(writeJson(details));
        rev.setChangedBy(actorId);
        rev.setCreatedAt(now);
        revisionRepository.save(rev);
    }

    @Transactional(readOnly = true)
    public SessionResultsResponse getSessionResults(UUID sessionId) {
        ExamSessionEntity session = findManagedSessionOrThrow(sessionId);

        List<ExamResultEntity> results = resultRepository.findBySessionIdOrderByScoredAtDesc(sessionId);
        Map<UUID, ExamAttemptEntity> attemptMap = new HashMap<>();
        List<ExamAttemptEntity> attempts = attemptRepository.findBySessionIdOrderByCreatedAtDesc(sessionId);
        attempts.forEach(a -> attemptMap.put(a.getId(), a));
        // The average takes one attempt per student, as the report does. The list still shows every attempt.
        Set<UUID> countedAttemptIds = new HashSet<>();
        CountedAttempts.byStudent(attempts).values().stream()
                .filter(CountedAttempts::isSubmitted)
                .forEach(a -> countedAttemptIds.add(a.getId()));

        List<UUID> studentIds = results.stream().map(ExamResultEntity::getStudentId).distinct().toList();
        Map<UUID, UserEntity> userMap = new HashMap<>();
        for (UserEntity u : userRepository.findWithProfileByIdIn(studentIds)) {
            userMap.put(u.getId(), u);
        }

        List<ResultSummaryItem> items = new ArrayList<>();
        BigDecimal sum = BigDecimal.ZERO;
        int countedResults = 0;
        int publishedCount = 0;

        for (ExamResultEntity r : results) {
            ExamAttemptEntity att = attemptMap.get(r.getAttemptId());
            UserEntity u = userMap.get(r.getStudentId());
            if (r.isPublished()) publishedCount++;
            if (countedAttemptIds.contains(r.getAttemptId())) {
                sum = sum.add(r.getFinalScore());
                countedResults++;
            }
            items.add(new ResultSummaryItem(
                    r.getId(),
                    r.getAttemptId(),
                    r.getStudentId(),
                    u != null ? u.getUsername() : "—",
                    (u != null && u.getProfile() != null) ? u.getProfile().getFullName() : "—",
                    (u != null && u.getProfile() != null) ? u.getProfile().getStudentOrStaffCode() : null,
                    att != null ? att.getStatus() : "SUBMITTED",
                    att != null ? att.getSubmissionType() : null,
                    att != null ? att.getSubmittedAt() : r.getScoredAt(),
                    r.getRawScore(),
                    r.getFinalScore(),
                    r.getMaxScore(),
                    r.isPassed(),
                    r.isPublished(),
                    r.getPublishedAt(),
                    r.getCurrentRevisionNo()
            ));
        }

        BigDecimal avg = countedResults == 0
                ? BigDecimal.ZERO
                : sum.divide(BigDecimal.valueOf(countedResults), 2, RoundingMode.HALF_UP);

        // Load M01 questions so teacher can select a faulty question to adjust
        List<ExamVersionQuestionEntity> m01Qs = evqRepository
                .findByExamVersionIdAndVariantCodeOrderByDisplayOrderAsc(session.getExamVersionId(), "M01");
        Map<UUID, List<ExamQuestionOptionEntity>> optsByEvq = new HashMap<>();
        if (!m01Qs.isEmpty()) {
            List<UUID> qIds = m01Qs.stream().map(ExamVersionQuestionEntity::getId).toList();
            for (ExamQuestionOptionEntity opt : eqoRepository.findByExamVersionQuestionIdInOrderByDisplayOrderAsc(qIds)) {
                optsByEvq.computeIfAbsent(opt.getExamVersionQuestionId(), k -> new ArrayList<>()).add(opt);
            }
        }
        List<SessionQuestionRef> questionRefs = m01Qs.stream()
                .map(q -> new SessionQuestionRef(
                        q.getSourceQuestionId(),
                        q.getDisplayOrder(),
                        q.getContentSnapshot(),
                        q.getPoints(),
                        optsByEvq.getOrDefault(q.getId(), List.of()).stream()
                                .map(o -> new SessionOptionRef(o.getSourceOptionId(), o.getLabelSnapshot(), o.isCorrect()))
                                .toList()
                ))
                .toList();

        return new SessionResultsResponse(
                session.getId(),
                session.getCode(),
                session.getTitle(),
                results.size(),
                publishedCount,
                avg,
                questionRefs,
                items
        );
    }

    @Transactional
    public int publishSessionResults(UUID sessionId, PublishResultsRequest req) {
        ExamSessionEntity session = findManagedSessionOrThrow(sessionId);
        // A reopened attempt is still being worked on; its old score must not go out.
        Set<UUID> submittedAttemptIds = new HashSet<>();
        attemptRepository.findBySessionIdAndStatusIn(sessionId, List.copyOf(SUBMITTED_STATES))
                .forEach(a -> submittedAttemptIds.add(a.getId()));
        List<ExamResultEntity> results = resultRepository.findBySessionIdOrderByScoredAtDesc(sessionId).stream()
                .filter(r -> submittedAttemptIds.contains(r.getAttemptId()))
                .toList();
        Instant now = Instant.now();
        int newlyPublished = 0;
        for (ExamResultEntity r : results) {
            if (!r.isPublished()) {
                r.setPublished(true);
                r.setPublishedAt(now);
                resultRepository.save(r);
                newlyPublished++;
            }
        }
        String reason = req != null && req.reason() != null && !req.reason().isBlank() ? req.reason().trim() : "Công bố kết quả ca thi";
        auditService.record("RESULT_PUBLISH", "EXAM_SESSION", session.getId().toString(), reason,
                Map.of("publishedBefore", results.size() - newlyPublished),
                Map.of("publishedAfter", results.size()));
        return newlyPublished;
    }

    @Transactional
    public void publishIfAfterSessionClose(ExamSessionEntity session) {
        if (!"AFTER_SESSION_CLOSE".equals(resolveReleaseMode(session))) {
            return;
        }
        List<ExamResultEntity> results = resultRepository.findBySessionIdOrderByScoredAtDesc(session.getId());
        Instant now = Instant.now();
        for (ExamResultEntity r : results) {
            if (!r.isPublished()) {
                r.setPublished(true);
                r.setPublishedAt(now);
                resultRepository.save(r);
            }
        }
    }

    @Transactional
    public RecalculateResponse recalculateForFaultyQuestion(UUID sessionId, RecalculateRequest req) {
        String adjType = req.adjustmentType().trim().toUpperCase(Locale.ROOT);
        if (!VALID_ADJUSTMENTS.contains(adjType)) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Unsupported adjustmentType");
        }
        if ("MULTI_CORRECT".equals(adjType) && (req.acceptedSourceOptionIds() == null || req.acceptedSourceOptionIds().isEmpty())) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "acceptedSourceOptionIds required for MULTI_CORRECT");
        }

        ExamSessionEntity session = findManagedSessionOrThrow(sessionId);
        ExamVersionEntity examVer = examVersionRepository.findById(session.getExamVersionId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam version not found"));

        boolean questionInExam = evqRepository
                .findByExamVersionIdOrderByVariantCodeAscDisplayOrderAsc(session.getExamVersionId())
                .stream()
                .anyMatch(q -> q.getSourceQuestionId().equals(req.sourceQuestionId()));
        if (!questionInExam) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Question not found in this exam version");
        }

        Set<UUID> accepted = "MULTI_CORRECT".equals(adjType) ? new HashSet<>(req.acceptedSourceOptionIds()) : Set.of();
        Adjustment adjustment = new Adjustment(adjType, req.sourceQuestionId(), accepted);

        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        Instant now = Instant.now();
        adjustmentRepository.lockGrading(sessionId.toString());
        saveAdjustment(sessionId, adjustment, req.reason().trim(), actor.userId(), now);

        int affected = 0;

        for (ExamResultEntity result : resultRepository.findBySessionIdOrderByScoredAtDesc(sessionId)) {
            if (!result.getExamVersionId().equals(session.getExamVersionId())) continue;
            List<ExamResultDetailEntity> details = detailRepository.findByResultId(result.getId());
            if (!applyAdjustment(adjustment, details)) continue;

            BigDecimal previousScore = result.getFinalScore();
            applyTotals(result, details, examVer);
            result.setCurrentRevisionNo(result.getCurrentRevisionNo() + 1);
            resultRepository.save(result);
            detailRepository.saveAll(details);
            saveRevision(result, previousScore, adjType, req.reason().trim(), Map.of(
                    "sourceQuestionId", req.sourceQuestionId().toString(),
                    "adjustmentType", adjType,
                    "acceptedSourceOptionIds", accepted
            ), actor.userId(), now);
            affected++;
        }

        auditService.record("RESULT_RECALCULATE", "EXAM_SESSION", session.getId().toString(), req.reason().trim(),
                Map.of("sourceQuestionId", req.sourceQuestionId().toString()),
                Map.of("adjustmentType", adjType, "affectedResults", affected));

        return new RecalculateResponse(sessionId, affected, adjType);
    }

    private void saveAdjustment(UUID sessionId, Adjustment adjustment, String reason, UUID actorId, Instant now) {
        SessionGradingAdjustmentEntity entity = new SessionGradingAdjustmentEntity();
        entity.setId(UUID.randomUUID());
        entity.setSessionId(sessionId);
        entity.setSourceQuestionId(adjustment.sourceQuestionId());
        entity.setAdjustmentType(adjustment.type());
        entity.setAcceptedSourceOptionIdsJson(writeJson(adjustment.acceptedSourceOptionIds()));
        entity.setReason(reason);
        entity.setCreatedBy(actorId);
        entity.setCreatedAt(now);
        adjustmentRepository.save(entity);
    }

    @Transactional(readOnly = true)
    public List<ResultRevisionView> listRevisions(UUID resultId) {
        ExamResultEntity result = resultRepository.findById(resultId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam result not found"));
        sessionAccessGuard.enforceManage(SecurityUtils.requirePrincipal(), result.getSessionId());
        return revisionRepository.findByResultIdOrderByRevisionNoDesc(resultId).stream()
                .map(r -> new ResultRevisionView(
                        r.getId(),
                        r.getRevisionNo(),
                        r.getPreviousScore(),
                        r.getNewScore(),
                        r.getAdjustmentType(),
                        r.getReason(),
                        r.getChangedBy(),
                        r.getCreatedAt()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public StudentAttemptReceipt getAttemptReceipt(UUID attemptId) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findById(attemptId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));

        boolean isStaff = !attempt.getStudentId().equals(actor.userId());
        if (isStaff) {
            if (!actor.hasPermission("RESULT_READ")) {
                throw new AppException(ErrorCode.ACCESS_DENIED, "Cannot view another student's receipt");
            }
            sessionAccessGuard.enforceManage(actor, attempt.getSessionId());
        }

        ExamSessionEntity session = sessionRepository.findById(attempt.getSessionId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam session not found"));
        List<AttemptQuestionEntity> aqs = attemptQuestionRepository.findByAttemptIdOrderByDisplayOrderAsc(attemptId);
        List<StudentAnswerEntity> answers = studentAnswerRepository.findByAttemptId(attemptId);
        int answeredCount = (int) answers.stream()
                .filter(a -> !parseUuidList(a.getSelectedOptionIdsJson()).isEmpty())
                .count();

        Optional<ExamResultEntity> resultOpt = resultRepository.findByAttemptId(attemptId);
        boolean canShowScore = resultOpt.isPresent() && (isStaff
                || (resultOpt.get().isPublished() && SUBMITTED_STATES.contains(attempt.getStatus())));

        if (!canShowScore) {
            return new StudentAttemptReceipt(
                    attempt.getId(),
                    session.getId(),
                    session.getTitle(),
                    attempt.getStatus(),
                    attempt.getSubmissionType(),
                    attempt.getStartedAt(),
                    attempt.getSubmittedAt(),
                    answeredCount,
                    aqs.size(),
                    false,
                    null,
                    null,
                    null,
                    null,
                    List.of()
            );
        }

        ExamResultEntity res = resultOpt.get();
        Map<UUID, Integer> orderByEvq = new HashMap<>();
        aqs.forEach(q -> orderByEvq.put(q.getExamVersionQuestionId(), q.getDisplayOrder()));

        List<ExamResultDetailEntity> details = detailRepository.findByResultId(res.getId());
        Map<UUID, ExamVersionQuestionEntity> evqMap = new HashMap<>();
        evqRepository.findAllById(details.stream().map(ExamResultDetailEntity::getExamVersionQuestionId).toList())
                .forEach(q -> evqMap.put(q.getId(), q));

        List<StudentReceiptDetail> detailViews = details.stream()
                .sorted(Comparator.comparingInt(d -> orderByEvq.getOrDefault(d.getExamVersionQuestionId(), 999)))
                .map(d -> {
                    ExamVersionQuestionEntity evq = evqMap.get(d.getExamVersionQuestionId());
                    return new StudentReceiptDetail(
                            d.getExamVersionQuestionId(),
                            orderByEvq.getOrDefault(d.getExamVersionQuestionId(), 0),
                            evq != null ? evq.getContentSnapshot() : "",
                            parseUuidList(d.getSelectedOptionIdsJson()),
                            d.isCorrect(),
                            d.getEarnedPoints(),
                            d.getMaxPoints(),
                            d.getGradingNote()
                    );
                })
                .toList();

        return new StudentAttemptReceipt(
                attempt.getId(),
                session.getId(),
                session.getTitle(),
                attempt.getStatus(),
                attempt.getSubmissionType(),
                attempt.getStartedAt(),
                attempt.getSubmittedAt(),
                answeredCount,
                aqs.size(),
                res.isPublished(),
                res.getFinalScore(),
                res.getMaxScore(),
                res.isPassed(),
                res.getPublishedAt(),
                detailViews
        );
    }

    private boolean isReleasedOnScoring(ExamSessionEntity session) {
        return switch (resolveReleaseMode(session)) {
            case "IMMEDIATE" -> true;
            case "AFTER_SESSION_CLOSE" -> Set.of("CLOSED", "ARCHIVED").contains(session.getStatus());
            default -> false;
        };
    }

    private ExamSessionEntity findManagedSessionOrThrow(UUID sessionId) {
        ExamSessionEntity session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam session not found"));
        sessionAccessGuard.enforceManage(SecurityUtils.requirePrincipal(), sessionId);
        return session;
    }

    private String resolveReleaseMode(ExamSessionEntity session) {
        Optional<ExamSessionPolicyVersionEntity> pv = sessionPolicyRepository
                .findBySessionIdAndVersionNo(session.getId(), session.getActivePolicyVersionNo());
        if (pv.isPresent()) {
            try {
                JsonNode node = objectMapper.readTree(pv.get().getPolicySnapshotJson());
                if (node.has("resultReleaseMode")) {
                    return node.get("resultReleaseMode").asText("MANUAL_PUBLISH");
                }
            } catch (Exception ignored) {
            }
        }
        return "MANUAL_PUBLISH";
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
}
