package com.examguard.modules.scoring.service;

import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.modules.audit.service.AuditService;
import com.examguard.modules.attempts.entity.AttemptQuestionEntity;
import com.examguard.modules.attempts.entity.ExamAttemptEntity;
import com.examguard.modules.attempts.entity.StudentAnswerEntity;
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
import com.examguard.modules.scoring.repository.ExamResultDetailRepository;
import com.examguard.modules.scoring.repository.ExamResultRepository;
import com.examguard.modules.scoring.repository.ResultRevisionRepository;
import com.examguard.modules.sessions.entity.ExamSessionEntity;
import com.examguard.modules.sessions.entity.ExamSessionPolicyVersionEntity;
import com.examguard.modules.sessions.repository.ExamSessionPolicyVersionRepository;
import com.examguard.modules.sessions.repository.ExamSessionRepository;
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

@Service
public class ScoringService {

    private static final Set<String> VALID_ADJUSTMENTS = Set.of("EXCLUDE_QUESTION", "AWARD_ALL", "MULTI_CORRECT");

    private final ExamResultRepository resultRepository;
    private final ExamResultDetailRepository detailRepository;
    private final ResultRevisionRepository revisionRepository;
    private final ExamAttemptRepository attemptRepository;
    private final AttemptQuestionRepository attemptQuestionRepository;
    private final StudentAnswerRepository studentAnswerRepository;
    private final ExamSessionRepository sessionRepository;
    private final ExamSessionPolicyVersionRepository sessionPolicyRepository;
    private final ExamVersionRepository examVersionRepository;
    private final ExamVersionQuestionRepository evqRepository;
    private final ExamQuestionOptionRepository eqoRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    public ScoringService(
            ExamResultRepository resultRepository,
            ExamResultDetailRepository detailRepository,
            ResultRevisionRepository revisionRepository,
            ExamAttemptRepository attemptRepository,
            AttemptQuestionRepository attemptQuestionRepository,
            StudentAnswerRepository studentAnswerRepository,
            ExamSessionRepository sessionRepository,
            ExamSessionPolicyVersionRepository sessionPolicyRepository,
            ExamVersionRepository examVersionRepository,
            ExamVersionQuestionRepository evqRepository,
            ExamQuestionOptionRepository eqoRepository,
            UserRepository userRepository,
            AuditService auditService,
            ObjectMapper objectMapper
    ) {
        this.resultRepository = resultRepository;
        this.detailRepository = detailRepository;
        this.revisionRepository = revisionRepository;
        this.attemptRepository = attemptRepository;
        this.attemptQuestionRepository = attemptQuestionRepository;
        this.studentAnswerRepository = studentAnswerRepository;
        this.sessionRepository = sessionRepository;
        this.sessionPolicyRepository = sessionPolicyRepository;
        this.examVersionRepository = examVersionRepository;
        this.evqRepository = evqRepository;
        this.eqoRepository = eqoRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public ExamResultEntity scoreAttempt(ExamAttemptEntity attempt) {
        Optional<ExamResultEntity> existing = resultRepository.findByAttemptId(attempt.getId());
        if (existing.isPresent()) {
            return existing.get();
        }

        ExamVersionEntity examVer = examVersionRepository.findById(attempt.getExamVersionId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam version not found"));
        ExamSessionEntity session = sessionRepository.findById(attempt.getSessionId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam session not found"));

        List<AttemptQuestionEntity> aqs = attemptQuestionRepository.findByAttemptIdOrderByDisplayOrderAsc(attempt.getId());
        List<UUID> evqIds = aqs.stream().map(AttemptQuestionEntity::getExamVersionQuestionId).toList();

        Map<UUID, ExamVersionQuestionEntity> evqMap = new HashMap<>();
        for (ExamVersionQuestionEntity q : evqRepository.findAllById(evqIds)) {
            evqMap.put(q.getId(), q);
        }

        Map<UUID, Set<UUID>> correctOptionsByEvq = new HashMap<>();
        if (!evqIds.isEmpty()) {
            for (ExamQuestionOptionEntity opt : eqoRepository.findByExamVersionQuestionIdInOrderByDisplayOrderAsc(evqIds)) {
                if (opt.isCorrect()) {
                    correctOptionsByEvq.computeIfAbsent(opt.getExamVersionQuestionId(), k -> new HashSet<>()).add(opt.getId());
                }
            }
        }

        Map<UUID, StudentAnswerEntity> answerMap = new HashMap<>();
        for (StudentAnswerEntity ans : studentAnswerRepository.findByAttemptId(attempt.getId())) {
            answerMap.put(ans.getExamVersionQuestionId(), ans);
        }

        Instant now = Instant.now();
        UUID resultId = UUID.randomUUID();
        BigDecimal rawScore = BigDecimal.ZERO;
        BigDecimal maxScore = BigDecimal.ZERO;
        List<ExamResultDetailEntity> details = new ArrayList<>();

        for (AttemptQuestionEntity aq : aqs) {
            ExamVersionQuestionEntity evq = evqMap.get(aq.getExamVersionQuestionId());
            if (evq == null) continue;
            maxScore = maxScore.add(evq.getPoints());

            StudentAnswerEntity ans = answerMap.get(evq.getId());
            List<UUID> selected = ans != null ? parseUuidList(ans.getSelectedOptionIdsJson()) : List.of();
            Set<UUID> selectedSet = new HashSet<>(selected);
            Set<UUID> correctSet = correctOptionsByEvq.getOrDefault(evq.getId(), Set.of());

            boolean isCorrect = !correctSet.isEmpty() && selectedSet.equals(correctSet);
            BigDecimal earned = isCorrect ? evq.getPoints() : BigDecimal.ZERO;
            rawScore = rawScore.add(earned);

            ExamResultDetailEntity detail = new ExamResultDetailEntity();
            detail.setId(UUID.randomUUID());
            detail.setResultId(resultId);
            detail.setExamVersionQuestionId(evq.getId());
            detail.setSelectedOptionIdsJson(ans != null ? ans.getSelectedOptionIdsJson() : "[]");
            detail.setCorrect(isCorrect);
            detail.setEarnedPoints(earned.setScale(2, RoundingMode.HALF_UP));
            detail.setMaxPoints(evq.getPoints().setScale(2, RoundingMode.HALF_UP));
            details.add(detail);
        }

        BigDecimal finalScore = rawScore.setScale(2, RoundingMode.HALF_UP);
        BigDecimal normalizedMax = maxScore.setScale(2, RoundingMode.HALF_UP);
        boolean passed = finalScore.compareTo(examVer.getPassingScore()) >= 0;

        String releaseMode = resolveReleaseMode(session);
        boolean immediatePublish = "IMMEDIATE".equals(releaseMode);

        ExamResultEntity result = new ExamResultEntity();
        result.setId(resultId);
        result.setAttemptId(attempt.getId());
        result.setSessionId(attempt.getSessionId());
        result.setExamVersionId(attempt.getExamVersionId());
        result.setStudentId(attempt.getStudentId());
        result.setCurrentRevisionNo(1);
        result.setRawScore(finalScore);
        result.setFinalScore(finalScore);
        result.setMaxScore(normalizedMax);
        result.setPassed(passed);
        result.setPublished(immediatePublish);
        result.setPublishedAt(immediatePublish ? now : null);
        result.setScoredAt(now);

        resultRepository.save(result);
        detailRepository.saveAll(details);
        return result;
    }

    @Transactional(readOnly = true)
    public SessionResultsResponse getSessionResults(UUID sessionId) {
        ExamSessionEntity session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam session not found"));

        List<ExamResultEntity> results = resultRepository.findBySessionIdOrderByScoredAtDesc(sessionId);
        Map<UUID, ExamAttemptEntity> attemptMap = new HashMap<>();
        for (ExamAttemptEntity a : attemptRepository.findBySessionIdOrderByCreatedAtDesc(sessionId)) {
            attemptMap.put(a.getId(), a);
        }

        List<UUID> studentIds = results.stream().map(ExamResultEntity::getStudentId).distinct().toList();
        Map<UUID, UserEntity> userMap = new HashMap<>();
        for (UserEntity u : userRepository.findAllById(studentIds)) {
            userMap.put(u.getId(), u);
        }

        List<ResultSummaryItem> items = new ArrayList<>();
        BigDecimal sum = BigDecimal.ZERO;
        int publishedCount = 0;

        for (ExamResultEntity r : results) {
            ExamAttemptEntity att = attemptMap.get(r.getAttemptId());
            UserEntity u = userMap.get(r.getStudentId());
            if (r.isPublished()) publishedCount++;
            sum = sum.add(r.getFinalScore());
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

        BigDecimal avg = results.isEmpty()
                ? BigDecimal.ZERO
                : sum.divide(BigDecimal.valueOf(results.size()), 2, RoundingMode.HALF_UP);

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
        ExamSessionEntity session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam session not found"));
        List<ExamResultEntity> results = resultRepository.findBySessionIdOrderByScoredAtDesc(sessionId);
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

        ExamSessionEntity session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam session not found"));
        ExamVersionEntity examVer = examVersionRepository.findById(session.getExamVersionId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam version not found"));

        // Find all ExamVersionQuestionEntity rows across all variants M01..Mnn matching sourceQuestionId
        List<ExamVersionQuestionEntity> matchingEvqs = evqRepository
                .findByExamVersionIdOrderByVariantCodeAscDisplayOrderAsc(session.getExamVersionId())
                .stream()
                .filter(q -> q.getSourceQuestionId().equals(req.sourceQuestionId()))
                .toList();
        if (matchingEvqs.isEmpty()) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Question not found in this exam version");
        }
        Set<UUID> targetEvqIds = new HashSet<>();
        matchingEvqs.forEach(q -> targetEvqIds.add(q.getId()));

        // Map optionId -> sourceOptionId for MULTI_CORRECT
        Map<UUID, UUID> optionIdToSourceOptionId = new HashMap<>();
        if ("MULTI_CORRECT".equals(adjType)) {
            for (ExamQuestionOptionEntity opt : eqoRepository.findByExamVersionQuestionIdInOrderByDisplayOrderAsc(new ArrayList<>(targetEvqIds))) {
                optionIdToSourceOptionId.put(opt.getId(), opt.getSourceOptionId());
            }
        }
        Set<UUID> acceptedSourceOpts = req.acceptedSourceOptionIds() != null
                ? new HashSet<>(req.acceptedSourceOptionIds())
                : Set.of();

        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        Instant now = Instant.now();
        List<ExamResultEntity> results = resultRepository.findBySessionIdOrderByScoredAtDesc(sessionId);
        int affected = 0;

        for (ExamResultEntity result : results) {
            List<ExamResultDetailEntity> details = detailRepository.findByResultId(result.getId());
            boolean touched = false;
            for (ExamResultDetailEntity d : details) {
                if (!targetEvqIds.contains(d.getExamVersionQuestionId())) continue;
                touched = true;
                switch (adjType) {
                    case "EXCLUDE_QUESTION" -> {
                        d.setCorrect(false);
                        d.setEarnedPoints(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
                        d.setMaxPoints(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
                        d.setGradingNote("Loại câu hỏi lỗi");
                    }
                    case "AWARD_ALL" -> {
                        d.setCorrect(true);
                        d.setEarnedPoints(d.getMaxPoints());
                        d.setGradingNote("Cộng điểm toàn ca");
                    }
                    case "MULTI_CORRECT" -> {
                        List<UUID> selected = parseUuidList(d.getSelectedOptionIdsJson());
                        boolean anyAccepted = !selected.isEmpty() && selected.stream()
                                .map(optionIdToSourceOptionId::get)
                                .allMatch(acceptedSourceOpts::contains);
                        d.setCorrect(anyAccepted);
                        d.setEarnedPoints(anyAccepted ? d.getMaxPoints() : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
                        d.setGradingNote("Chấp nhận nhiều đáp án đúng");
                    }
                }
                detailRepository.save(d);
            }

            if (touched) {
                BigDecimal prevScore = result.getFinalScore();
                BigDecimal newFinal = details.stream()
                        .map(ExamResultDetailEntity::getEarnedPoints)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)
                        .setScale(2, RoundingMode.HALF_UP);
                BigDecimal newMax = details.stream()
                        .map(ExamResultDetailEntity::getMaxPoints)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)
                        .setScale(2, RoundingMode.HALF_UP);

                int nextRev = result.getCurrentRevisionNo() + 1;
                result.setCurrentRevisionNo(nextRev);
                result.setFinalScore(newFinal);
                result.setMaxScore(newMax);
                result.setPassed(newFinal.compareTo(examVer.getPassingScore()) >= 0);
                resultRepository.save(result);

                ResultRevisionEntity rev = new ResultRevisionEntity();
                rev.setId(UUID.randomUUID());
                rev.setResultId(result.getId());
                rev.setRevisionNo(nextRev);
                rev.setPreviousScore(prevScore);
                rev.setNewScore(newFinal);
                rev.setAdjustmentType(adjType);
                rev.setReason(req.reason().trim());
                rev.setDetailsJson(writeJson(Map.of(
                        "sourceQuestionId", req.sourceQuestionId().toString(),
                        "adjustmentType", adjType
                )));
                rev.setChangedBy(actor.userId());
                rev.setCreatedAt(now);
                revisionRepository.save(rev);
                affected++;
            }
        }

        auditService.record("RESULT_RECALCULATE", "EXAM_SESSION", session.getId().toString(), req.reason().trim(),
                Map.of("sourceQuestionId", req.sourceQuestionId().toString()),
                Map.of("adjustmentType", adjType, "affectedResults", affected));

        return new RecalculateResponse(sessionId, affected, adjType);
    }

    @Transactional(readOnly = true)
    public List<ResultRevisionView> listRevisions(UUID resultId) {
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

        boolean isStaff = actor.hasPermission("RESULT_READ") || actor.hasRole("ADMIN");
        if (!isStaff && !attempt.getStudentId().equals(actor.userId())) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "Cannot view another student's receipt");
        }

        ExamSessionEntity session = sessionRepository.findById(attempt.getSessionId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam session not found"));
        List<AttemptQuestionEntity> aqs = attemptQuestionRepository.findByAttemptIdOrderByDisplayOrderAsc(attemptId);
        List<StudentAnswerEntity> answers = studentAnswerRepository.findByAttemptId(attemptId);
        int answeredCount = (int) answers.stream()
                .filter(a -> !parseUuidList(a.getSelectedOptionIdsJson()).isEmpty())
                .count();

        Optional<ExamResultEntity> resultOpt = resultRepository.findByAttemptId(attemptId);
        boolean canShowScore = resultOpt.isPresent() && (resultOpt.get().isPublished() || isStaff);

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
