package com.examguard.modules.exams.service;

import com.examguard.common.dto.PageResponse;
import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.modules.audit.service.AuditService;
import com.examguard.modules.exams.dto.ExamDtos.*;
import com.examguard.modules.exams.entity.*;
import com.examguard.modules.exams.repository.*;
import com.examguard.modules.organization.repository.SubjectRepository;
import com.examguard.modules.questions.dto.QuestionDtos.AttachmentView;
import com.examguard.modules.questions.entity.*;
import com.examguard.modules.questions.repository.*;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.SecurityUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Service
public class ExamService {

    private static final Set<String> VALID_RELEASE_MODES = Set.of("IMMEDIATE", "AFTER_SESSION_CLOSE", "MANUAL_PUBLISH");
    private static final Set<String> VALID_DIFFICULTIES = Set.of("EASY", "MEDIUM", "HARD");

    private final ExamPolicyRepository policyRepository;
    private final ExamTemplateRepository templateRepository;
    private final ExamRepository examRepository;
    private final ExamVersionRepository examVersionRepository;
    private final ExamVersionQuestionRepository evqRepository;
    private final ExamQuestionOptionRepository eqoRepository;
    private final SubjectRepository subjectRepository;
    private final QuestionRepository questionRepository;
    private final QuestionVersionRepository questionVersionRepository;
    private final QuestionOptionVersionRepository questionOptionVersionRepository;
    private final QuestionAttachmentRepository questionAttachmentRepository;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    public ExamService(
            ExamPolicyRepository policyRepository,
            ExamTemplateRepository templateRepository,
            ExamRepository examRepository,
            ExamVersionRepository examVersionRepository,
            ExamVersionQuestionRepository evqRepository,
            ExamQuestionOptionRepository eqoRepository,
            SubjectRepository subjectRepository,
            QuestionRepository questionRepository,
            QuestionVersionRepository questionVersionRepository,
            QuestionOptionVersionRepository questionOptionVersionRepository,
            QuestionAttachmentRepository questionAttachmentRepository,
            AuditService auditService,
            ObjectMapper objectMapper
    ) {
        this.policyRepository = policyRepository;
        this.templateRepository = templateRepository;
        this.examRepository = examRepository;
        this.examVersionRepository = examVersionRepository;
        this.evqRepository = evqRepository;
        this.eqoRepository = eqoRepository;
        this.subjectRepository = subjectRepository;
        this.questionRepository = questionRepository;
        this.questionVersionRepository = questionVersionRepository;
        this.questionOptionVersionRepository = questionOptionVersionRepository;
        this.questionAttachmentRepository = questionAttachmentRepository;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
    }

    // =========================================================================
    // 1. EXAM POLICIES
    // =========================================================================

    @Transactional(readOnly = true)
    public List<PolicyResponse> listPolicies() {
        return policyRepository.findAllByOrderByCreatedAtAsc().stream()
                .map(this::toPolicyResponse)
                .toList();
    }

    @Transactional
    public PolicyResponse createPolicy(PolicyRequest req) {
        String mode = validateReleaseMode(req.resultReleaseMode());
        if (policyRepository.existsByNameIgnoreCase(req.name().trim())) {
            throw new AppException(ErrorCode.DUPLICATE_RESOURCE, "Exam policy name already exists");
        }
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamPolicyEntity entity = new ExamPolicyEntity();
        entity.setId(UUID.randomUUID());
        applyPolicyFields(entity, req, mode);
        entity.setCreatedBy(actor.userId());
        entity.setCreatedAt(Instant.now());
        PolicyResponse resp = toPolicyResponse(policyRepository.save(entity));
        auditService.record("EXAM_POLICY_CREATE", "EXAM_POLICY", resp.id().toString(), null, null, resp);
        return resp;
    }

    @Transactional
    public PolicyResponse updatePolicy(UUID id, PolicyRequest req) {
        String mode = validateReleaseMode(req.resultReleaseMode());
        ExamPolicyEntity entity = policyRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam policy not found"));
        PolicyResponse before = toPolicyResponse(entity);
        applyPolicyFields(entity, req, mode);
        PolicyResponse after = toPolicyResponse(policyRepository.save(entity));
        auditService.record("EXAM_POLICY_UPDATE", "EXAM_POLICY", id.toString(), null, before, after);
        return after;
    }

    // =========================================================================
    // 2. EXAM TEMPLATES (BLUEPRINTS)
    // =========================================================================

    @Transactional(readOnly = true)
    public List<TemplateResponse> listTemplates(UUID subjectId) {
        List<ExamTemplateEntity> list = subjectId != null
                ? templateRepository.findBySubjectIdOrderByCreatedAtDesc(subjectId)
                : templateRepository.findAllByOrderByCreatedAtDesc();
        return list.stream().map(this::toTemplateResponse).toList();
    }

    @Transactional
    public TemplateResponse createTemplate(TemplateRequest req) {
        if (!subjectRepository.existsById(req.subjectId())) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Subject not found");
        }
        validateBlueprintRules(req.rules());
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamTemplateEntity entity = new ExamTemplateEntity();
        entity.setId(UUID.randomUUID());
        entity.setSubjectId(req.subjectId());
        entity.setName(req.name().trim());
        entity.setBlueprintJson(serializeRules(req.rules()));
        entity.setDefaultDurationMinutes(req.defaultDurationMinutes());
        entity.setCreatedBy(actor.userId());
        entity.setStatus("ACTIVE");
        entity.setCreatedAt(Instant.now());
        TemplateResponse resp = toTemplateResponse(templateRepository.save(entity));
        auditService.record("EXAM_TEMPLATE_CREATE", "EXAM_TEMPLATE", resp.id().toString(), null, null, resp);
        return resp;
    }

    // =========================================================================
    // 3. EXAMS CRUD, SNAPSHOTS, VERSIONING & COMPARE
    // =========================================================================

    @Transactional(readOnly = true)
    public PageResponse<ExamSummaryResponse> searchExams(
            UUID subjectId,
            String status,
            String q,
            int page,
            int size
    ) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);
        String cleanStatus = trimToNull(status);
        String cleanQ = trimToNull(q);

        Specification<ExamEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (subjectId != null) {
                predicates.add(cb.equal(root.get("subjectId"), subjectId));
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

        var result = examRepository.findAll(spec, PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "updatedAt")));
        List<ExamSummaryResponse> items = result.getContent().stream()
                .map(this::toSummaryResponse)
                .toList();
        return new PageResponse<>(items, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public ExamDetailResponse getExamDetail(UUID examId, Integer versionNo, String variantCode) {
        ExamEntity exam = findExamOrThrow(examId);
        int targetVersionNo = versionNo != null ? versionNo : exam.getCurrentVersionNo();
        ExamVersionEntity ver = examVersionRepository.findByExamIdAndVersionNo(examId, targetVersionNo)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam version not found"));
        String cleanVariant = (variantCode == null || variantCode.isBlank()) ? "M01" : variantCode.trim().toUpperCase(Locale.ROOT);
        return toDetailResponse(exam, ver, cleanVariant);
    }

    @Transactional
    public ExamDetailResponse createExam(CreateExamRequest req) {
        if (!subjectRepository.existsById(req.subjectId())) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Subject not found");
        }
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        if (examRepository.existsByCodeIgnoreCase(code)) {
            throw new AppException(ErrorCode.DUPLICATE_RESOURCE, "Exam code already exists");
        }

        UUID policyId = resolvePolicyId(req.policyId());
        List<ResolvedQuestionPick> picks = resolveQuestionPicks(req.subjectId(), req.questionItems(), req.blueprintRules(), req.templateId());

        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        Instant now = Instant.now();

        ExamEntity exam = new ExamEntity();
        exam.setId(UUID.randomUUID());
        exam.setSubjectId(req.subjectId());
        exam.setCode(code);
        exam.setTitle(req.title().trim());
        exam.setDescription(trimToNull(req.description()));
        exam.setCurrentVersionNo(1);
        exam.setStatus("DRAFT");
        exam.setOwnerId(actor.userId());
        exam.setCreatedAt(now);
        exam.setUpdatedAt(now);
        examRepository.save(exam);

        ExamVersionEntity version = new ExamVersionEntity();
        version.setId(UUID.randomUUID());
        version.setExamId(exam.getId());
        version.setVersionNo(1);
        version.setTitleSnapshot(exam.getTitle());
        version.setDurationMinutes(req.durationMinutes());
        version.setPassingScore(req.passingScore() != null ? req.passingScore() : new BigDecimal("5.00"));
        version.setShuffleQuestions(req.shuffleQuestions());
        version.setShuffleOptions(req.shuffleOptions());
        version.setVariantCount(req.variantCount());
        version.setPolicyId(policyId);
        version.setStatus("DRAFT");
        version.setCreatedAt(now);
        examVersionRepository.save(version);

        BigDecimal totalPoints = writeVariantSnapshot(version.getId(), "M01", picks);
        version.setTotalPoints(totalPoints);
        examVersionRepository.save(version);

        ExamDetailResponse resp = toDetailResponse(exam, version, "M01");
        auditService.record("EXAM_CREATE", "EXAM", exam.getId().toString(), null, null, Map.of(
                "code", exam.getCode(),
                "title", exam.getTitle(),
                "versionNo", 1,
                "questionCount", picks.size(),
                "totalPoints", totalPoints
        ));
        return resp;
    }

    @Transactional
    public ExamDetailResponse updateExam(UUID examId, UpdateExamRequest req) {
        ExamEntity exam = findExamOrThrow(examId);
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        enforceEditScope(exam, actor);

        ExamVersionEntity currentVer = examVersionRepository.findByExamIdAndVersionNo(examId, exam.getCurrentVersionNo())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam version not found"));

        if (!"DRAFT".equals(currentVer.getStatus())) {
            throw new AppException(ErrorCode.EXAM_ALREADY_PUBLISHED, "Exam version is already published and immutable");
        }

        Map<String, Object> before = Map.of(
                "title", exam.getTitle(),
                "durationMinutes", currentVer.getDurationMinutes(),
                "totalPoints", currentVer.getTotalPoints(),
                "variantCount", currentVer.getVariantCount()
        );

        UUID policyId = req.policyId() != null ? resolvePolicyId(req.policyId()) : currentVer.getPolicyId();

        exam.setTitle(req.title().trim());
        exam.setDescription(trimToNull(req.description()));
        exam.setUpdatedAt(Instant.now());
        examRepository.save(exam);

        currentVer.setTitleSnapshot(exam.getTitle());
        currentVer.setDurationMinutes(req.durationMinutes());
        currentVer.setPassingScore(req.passingScore() != null ? req.passingScore() : currentVer.getPassingScore());
        currentVer.setShuffleQuestions(req.shuffleQuestions());
        currentVer.setShuffleOptions(req.shuffleOptions());
        currentVer.setVariantCount(req.variantCount());
        currentVer.setPolicyId(policyId);

        if ((req.questionItems() != null && !req.questionItems().isEmpty())
                || (req.blueprintRules() != null && !req.blueprintRules().isEmpty())) {
            List<ResolvedQuestionPick> picks = resolveQuestionPicks(exam.getSubjectId(), req.questionItems(), req.blueprintRules(), null);
            evqRepository.deleteByExamVersionId(currentVer.getId());
            evqRepository.flush();
            BigDecimal totalPoints = writeVariantSnapshot(currentVer.getId(), "M01", picks);
            currentVer.setTotalPoints(totalPoints);
        }

        examVersionRepository.save(currentVer);

        Map<String, Object> after = Map.of(
                "title", exam.getTitle(),
                "durationMinutes", currentVer.getDurationMinutes(),
                "totalPoints", currentVer.getTotalPoints(),
                "variantCount", currentVer.getVariantCount()
        );
        auditService.record("EXAM_UPDATE", "EXAM", exam.getId().toString(), null, before, after);
        return toDetailResponse(exam, currentVer, "M01");
    }

    @Transactional
    public ExamDetailResponse publishExam(UUID examId, PublishExamRequest req) {
        ExamEntity exam = findExamOrThrow(examId);
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        enforceEditScope(exam, actor);

        ExamVersionEntity currentVer = examVersionRepository.findByExamIdAndVersionNo(examId, exam.getCurrentVersionNo())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam version not found"));

        if (!"DRAFT".equals(currentVer.getStatus())) {
            throw new AppException(ErrorCode.EXAM_ALREADY_PUBLISHED, "Current exam version is already published");
        }

        List<ExamVersionQuestionEntity> baseQuestions = evqRepository
                .findByExamVersionIdAndVariantCodeOrderByDisplayOrderAsc(currentVer.getId(), "M01");
        if (baseQuestions.isEmpty()) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Exam must contain at least one question before publishing");
        }

        // Load options for M01 before generating additional variants
        List<UUID> baseIds = baseQuestions.stream().map(ExamVersionQuestionEntity::getId).toList();
        Map<UUID, List<ExamQuestionOptionEntity>> baseOptionsByEvq = groupOptionsByEvq(baseIds);

        // Generate deterministic frozen variants M02..Mnn if variantCount > 1
        Random rng = new Random(currentVer.getId().getMostSignificantBits() ^ currentVer.getId().getLeastSignificantBits());
        for (int v = 2; v <= currentVer.getVariantCount(); v++) {
            String variantCode = String.format("M%02d", v);
            List<ExamVersionQuestionEntity> ordered = new ArrayList<>(baseQuestions);
            if (currentVer.isShuffleQuestions()) {
                Collections.shuffle(ordered, rng);
            }
            int qOrder = 1;
            for (ExamVersionQuestionEntity srcEvq : ordered) {
                ExamVersionQuestionEntity copyEvq = new ExamVersionQuestionEntity();
                copyEvq.setId(UUID.randomUUID());
                copyEvq.setExamVersionId(currentVer.getId());
                copyEvq.setSourceQuestionId(srcEvq.getSourceQuestionId());
                copyEvq.setSourceQuestionVersionId(srcEvq.getSourceQuestionVersionId());
                copyEvq.setContentSnapshot(srcEvq.getContentSnapshot());
                copyEvq.setExplanationSnapshot(srcEvq.getExplanationSnapshot());
                copyEvq.setQuestionType(srcEvq.getQuestionType());
                copyEvq.setPoints(srcEvq.getPoints());
                copyEvq.setDisplayOrder(qOrder++);
                copyEvq.setVariantCode(variantCode);
                evqRepository.save(copyEvq);

                List<ExamQuestionOptionEntity> srcOpts = new ArrayList<>(baseOptionsByEvq.getOrDefault(srcEvq.getId(), List.of()));
                if (currentVer.isShuffleOptions()) {
                    Collections.shuffle(srcOpts, rng);
                }
                int oOrder = 1;
                for (ExamQuestionOptionEntity srcOpt : srcOpts) {
                    ExamQuestionOptionEntity copyOpt = new ExamQuestionOptionEntity();
                    copyOpt.setId(UUID.randomUUID());
                    copyOpt.setExamVersionQuestionId(copyEvq.getId());
                    copyOpt.setSourceOptionId(srcOpt.getSourceOptionId());
                    copyOpt.setLabelSnapshot(srcOpt.getLabelSnapshot());
                    copyOpt.setCorrect(srcOpt.isCorrect());
                    copyOpt.setDisplayOrder(oOrder++);
                    eqoRepository.save(copyOpt);
                }
            }
        }

        // Mark previously PUBLISHED versions as SUPERSEDED (without ever modifying their frozen snapshots)
        List<ExamVersionEntity> allVersions = examVersionRepository.findByExamIdOrderByVersionNoDesc(examId);
        for (ExamVersionEntity other : allVersions) {
            if (!other.getId().equals(currentVer.getId()) && "PUBLISHED".equals(other.getStatus())) {
                other.setStatus("SUPERSEDED");
                examVersionRepository.save(other);
            }
        }

        Instant now = Instant.now();
        currentVer.setStatus("PUBLISHED");
        currentVer.setPublishedAt(now);
        currentVer.setPublishedBy(actor.userId());
        examVersionRepository.save(currentVer);

        exam.setStatus("PUBLISHED");
        exam.setUpdatedAt(now);
        examRepository.save(exam);

        String reason = req != null ? trimToNull(req.reason()) : null;
        auditService.record("EXAM_PUBLISH", "EXAM", exam.getId().toString(), reason,
                Map.of("versionNo", currentVer.getVersionNo(), "status", "DRAFT"),
                Map.of("versionNo", currentVer.getVersionNo(), "status", "PUBLISHED", "variantCount", currentVer.getVariantCount()));

        return toDetailResponse(exam, currentVer, "M01");
    }

    @Transactional
    public ExamDetailResponse createNewVersion(UUID examId, CreateNewVersionRequest req) {
        ExamEntity exam = findExamOrThrow(examId);
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        enforceEditScope(exam, actor);

        ExamVersionEntity latestVer = examVersionRepository.findByExamIdAndVersionNo(examId, exam.getCurrentVersionNo())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam version not found"));

        if ("DRAFT".equals(latestVer.getStatus())) {
            throw new AppException(ErrorCode.EXAM_DRAFT_ALREADY_EXISTS, "A draft version already exists for this exam");
        }

        boolean refreshFromBank = req != null && req.refreshFromQuestionBank();
        int nextVersionNo = exam.getCurrentVersionNo() + 1;
        Instant now = Instant.now();

        ExamVersionEntity newVer = new ExamVersionEntity();
        newVer.setId(UUID.randomUUID());
        newVer.setExamId(exam.getId());
        newVer.setVersionNo(nextVersionNo);
        newVer.setTitleSnapshot(exam.getTitle());
        newVer.setDurationMinutes(latestVer.getDurationMinutes());
        newVer.setTotalPoints(latestVer.getTotalPoints());
        newVer.setPassingScore(latestVer.getPassingScore());
        newVer.setShuffleQuestions(latestVer.isShuffleQuestions());
        newVer.setShuffleOptions(latestVer.isShuffleOptions());
        newVer.setVariantCount(latestVer.getVariantCount());
        newVer.setPolicyId(latestVer.getPolicyId());
        newVer.setStatus("DRAFT");
        newVer.setCreatedAt(now);
        examVersionRepository.save(newVer);

        List<ExamVersionQuestionEntity> prevQuestions = evqRepository
                .findByExamVersionIdAndVariantCodeOrderByDisplayOrderAsc(latestVer.getId(), "M01");
        Map<UUID, List<ExamQuestionOptionEntity>> prevOptsByEvq = groupOptionsByEvq(
                prevQuestions.stream().map(ExamVersionQuestionEntity::getId).toList()
        );

        BigDecimal totalPoints = BigDecimal.ZERO;
        int order = 1;
        for (ExamVersionQuestionEntity prevQ : prevQuestions) {
            if (refreshFromBank) {
                QuestionEntity srcQ = questionRepository.findById(prevQ.getSourceQuestionId()).orElse(null);
                QuestionVersionEntity latestQv = srcQ != null
                        ? questionVersionRepository.findByQuestionIdAndVersionNo(srcQ.getId(), srcQ.getCurrentVersionNo()).orElse(null)
                        : null;
                if (srcQ != null && latestQv != null) {
                    BigDecimal pts = prevQ.getPoints();
                    saveQuestionSnapshotRow(newVer.getId(), "M01", order++, srcQ, latestQv, pts);
                    totalPoints = totalPoints.add(pts);
                    continue;
                }
            }
            ExamVersionQuestionEntity copy = new ExamVersionQuestionEntity();
            copy.setId(UUID.randomUUID());
            copy.setExamVersionId(newVer.getId());
            copy.setSourceQuestionId(prevQ.getSourceQuestionId());
            copy.setSourceQuestionVersionId(prevQ.getSourceQuestionVersionId());
            copy.setContentSnapshot(prevQ.getContentSnapshot());
            copy.setExplanationSnapshot(prevQ.getExplanationSnapshot());
            copy.setQuestionType(prevQ.getQuestionType());
            copy.setPoints(prevQ.getPoints());
            copy.setDisplayOrder(order++);
            copy.setVariantCode("M01");
            evqRepository.save(copy);

            for (ExamQuestionOptionEntity opt : prevOptsByEvq.getOrDefault(prevQ.getId(), List.of())) {
                ExamQuestionOptionEntity copyOpt = new ExamQuestionOptionEntity();
                copyOpt.setId(UUID.randomUUID());
                copyOpt.setExamVersionQuestionId(copy.getId());
                copyOpt.setSourceOptionId(opt.getSourceOptionId());
                copyOpt.setLabelSnapshot(opt.getLabelSnapshot());
                copyOpt.setCorrect(opt.isCorrect());
                copyOpt.setDisplayOrder(opt.getDisplayOrder());
                eqoRepository.save(copyOpt);
            }
            totalPoints = totalPoints.add(prevQ.getPoints());
        }

        newVer.setTotalPoints(totalPoints);
        examVersionRepository.save(newVer);

        exam.setCurrentVersionNo(nextVersionNo);
        exam.setUpdatedAt(now);
        examRepository.save(exam);

        String reason = req != null ? trimToNull(req.reason()) : null;
        auditService.record("EXAM_NEW_VERSION", "EXAM", exam.getId().toString(), reason,
                Map.of("fromVersionNo", latestVer.getVersionNo()),
                Map.of("toVersionNo", nextVersionNo, "refreshFromQuestionBank", refreshFromBank));

        return toDetailResponse(exam, newVer, "M01");
    }

    @Transactional(readOnly = true)
    public VersionCompareResponse compareVersions(UUID examId, int fromVersionNo, int toVersionNo) {
        findExamOrThrow(examId);
        ExamVersionEntity fromVer = examVersionRepository.findByExamIdAndVersionNo(examId, fromVersionNo)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Source exam version not found"));
        ExamVersionEntity toVer = examVersionRepository.findByExamIdAndVersionNo(examId, toVersionNo)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Target exam version not found"));

        List<MetadataDiff> metaDiffs = new ArrayList<>();
        diffMeta(metaDiffs, "titleSnapshot", fromVer.getTitleSnapshot(), toVer.getTitleSnapshot());
        diffMeta(metaDiffs, "durationMinutes", String.valueOf(fromVer.getDurationMinutes()), String.valueOf(toVer.getDurationMinutes()));
        diffMeta(metaDiffs, "totalPoints", fromVer.getTotalPoints().toPlainString(), toVer.getTotalPoints().toPlainString());
        diffMeta(metaDiffs, "passingScore", fromVer.getPassingScore().toPlainString(), toVer.getPassingScore().toPlainString());
        diffMeta(metaDiffs, "variantCount", String.valueOf(fromVer.getVariantCount()), String.valueOf(toVer.getVariantCount()));
        diffMeta(metaDiffs, "shuffleQuestions", String.valueOf(fromVer.isShuffleQuestions()), String.valueOf(toVer.isShuffleQuestions()));
        diffMeta(metaDiffs, "shuffleOptions", String.valueOf(fromVer.isShuffleOptions()), String.valueOf(toVer.isShuffleOptions()));
        diffMeta(metaDiffs, "policyId", String.valueOf(fromVer.getPolicyId()), String.valueOf(toVer.getPolicyId()));

        List<ExamVersionQuestionEntity> fromQs = evqRepository.findByExamVersionIdAndVariantCodeOrderByDisplayOrderAsc(fromVer.getId(), "M01");
        List<ExamVersionQuestionEntity> toQs = evqRepository.findByExamVersionIdAndVariantCodeOrderByDisplayOrderAsc(toVer.getId(), "M01");

        Map<UUID, List<ExamQuestionOptionEntity>> fromOpts = groupOptionsByEvq(fromQs.stream().map(ExamVersionQuestionEntity::getId).toList());
        Map<UUID, List<ExamQuestionOptionEntity>> toOpts = groupOptionsByEvq(toQs.stream().map(ExamVersionQuestionEntity::getId).toList());

        Map<UUID, ExamVersionQuestionEntity> fromBySrc = new LinkedHashMap<>();
        fromQs.forEach(q -> fromBySrc.put(q.getSourceQuestionId(), q));
        Map<UUID, ExamVersionQuestionEntity> toBySrc = new LinkedHashMap<>();
        toQs.forEach(q -> toBySrc.put(q.getSourceQuestionId(), q));

        List<QuestionDiffItem> questionDiffs = new ArrayList<>();
        Set<UUID> allSrcIds = new LinkedHashSet<>();
        allSrcIds.addAll(fromBySrc.keySet());
        allSrcIds.addAll(toBySrc.keySet());

        for (UUID srcId : allSrcIds) {
            ExamVersionQuestionEntity fq = fromBySrc.get(srcId);
            ExamVersionQuestionEntity tq = toBySrc.get(srcId);
            if (fq == null) {
                questionDiffs.add(new QuestionDiffItem(srcId, "ADDED", null, tq.getContentSnapshot(), null, tq.getPoints(), "Thêm câu hỏi mới"));
            } else if (tq == null) {
                questionDiffs.add(new QuestionDiffItem(srcId, "REMOVED", fq.getContentSnapshot(), null, fq.getPoints(), null, "Xóa câu hỏi khỏi đề"));
            } else {
                List<String> changes = new ArrayList<>();
                if (!Objects.equals(fq.getContentSnapshot(), tq.getContentSnapshot())) {
                    changes.add("Đổi nội dung câu hỏi");
                }
                if (fq.getPoints().compareTo(tq.getPoints()) != 0) {
                    changes.add("Đổi điểm (" + fq.getPoints().stripTrailingZeros().toPlainString() + " -> " + tq.getPoints().stripTrailingZeros().toPlainString() + ")");
                }
                if (!optionsEqual(fromOpts.getOrDefault(fq.getId(), List.of()), toOpts.getOrDefault(tq.getId(), List.of()))) {
                    changes.add("Đổi lựa chọn / đáp án");
                }
                if (changes.isEmpty()) {
                    questionDiffs.add(new QuestionDiffItem(srcId, "UNCHANGED", fq.getContentSnapshot(), tq.getContentSnapshot(), fq.getPoints(), tq.getPoints(), "Không đổi"));
                } else {
                    questionDiffs.add(new QuestionDiffItem(srcId, "MODIFIED", fq.getContentSnapshot(), tq.getContentSnapshot(), fq.getPoints(), tq.getPoints(), String.join("; ", changes)));
                }
            }
        }

        return new VersionCompareResponse(examId, fromVersionNo, toVersionNo, metaDiffs, questionDiffs);
    }

    @Transactional(readOnly = true)
    public StudentExamPreviewResponse studentPreview(UUID examId, Integer versionNo, String variantCode) {
        ExamEntity exam = findExamOrThrow(examId);
        int targetVersionNo = versionNo != null ? versionNo : exam.getCurrentVersionNo();
        ExamVersionEntity ver = examVersionRepository.findByExamIdAndVersionNo(examId, targetVersionNo)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam version not found"));
        String cleanVariant = (variantCode == null || variantCode.isBlank()) ? "M01" : variantCode.trim().toUpperCase(Locale.ROOT);

        List<ExamVersionQuestionEntity> questions = evqRepository
                .findByExamVersionIdAndVariantCodeOrderByDisplayOrderAsc(ver.getId(), cleanVariant);
        Map<UUID, List<ExamQuestionOptionEntity>> optsByEvq = groupOptionsByEvq(
                questions.stream().map(ExamVersionQuestionEntity::getId).toList()
        );

        // Strictly map to StudentQuestionPreview / StudentOptionPreview (physically no isCorrect or explanation)
        List<StudentQuestionPreview> safeQuestions = questions.stream().map(q -> {
            List<StudentOptionPreview> safeOpts = optsByEvq.getOrDefault(q.getId(), List.of()).stream()
                    .map(o -> new StudentOptionPreview(o.getId(), o.getLabelSnapshot(), o.getDisplayOrder()))
                    .toList();
            List<AttachmentView> atts = loadAttachments(q.getSourceQuestionVersionId());
            return new StudentQuestionPreview(
                    q.getId(),
                    q.getContentSnapshot(),
                    q.getQuestionType(),
                    q.getPoints(),
                    q.getDisplayOrder(),
                    safeOpts,
                    atts
            );
        }).toList();

        return new StudentExamPreviewResponse(
                exam.getId(),
                exam.getCode(),
                ver.getTitleSnapshot(),
                ver.getVersionNo(),
                cleanVariant,
                ver.getDurationMinutes(),
                ver.getTotalPoints(),
                safeQuestions
        );
    }

    @Transactional
    public ExamDetailResponse cloneExam(UUID examId, CloneExamRequest req) {
        ExamEntity src = findExamOrThrow(examId);
        ExamVersionEntity srcVer = examVersionRepository.findByExamIdAndVersionNo(examId, src.getCurrentVersionNo())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam version not found"));

        String newCode = (req != null && req.newCode() != null && !req.newCode().isBlank())
                ? req.newCode().trim().toUpperCase(Locale.ROOT)
                : (src.getCode() + "-COPY-" + UUID.randomUUID().toString().substring(0, 4).toUpperCase(Locale.ROOT));
        if (examRepository.existsByCodeIgnoreCase(newCode)) {
            throw new AppException(ErrorCode.DUPLICATE_RESOURCE, "Exam code already exists");
        }
        String newTitle = (req != null && req.newTitle() != null && !req.newTitle().isBlank())
                ? req.newTitle().trim()
                : src.getTitle() + " (Bản sao)";

        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        Instant now = Instant.now();

        ExamEntity clone = new ExamEntity();
        clone.setId(UUID.randomUUID());
        clone.setSubjectId(src.getSubjectId());
        clone.setCode(newCode);
        clone.setTitle(newTitle);
        clone.setDescription(src.getDescription());
        clone.setCurrentVersionNo(1);
        clone.setStatus("DRAFT");
        clone.setOwnerId(actor.userId());
        clone.setCreatedAt(now);
        clone.setUpdatedAt(now);
        examRepository.save(clone);

        ExamVersionEntity cloneVer = new ExamVersionEntity();
        cloneVer.setId(UUID.randomUUID());
        cloneVer.setExamId(clone.getId());
        cloneVer.setVersionNo(1);
        cloneVer.setTitleSnapshot(newTitle);
        cloneVer.setDurationMinutes(srcVer.getDurationMinutes());
        cloneVer.setTotalPoints(srcVer.getTotalPoints());
        cloneVer.setPassingScore(srcVer.getPassingScore());
        cloneVer.setShuffleQuestions(srcVer.isShuffleQuestions());
        cloneVer.setShuffleOptions(srcVer.isShuffleOptions());
        cloneVer.setVariantCount(srcVer.getVariantCount());
        cloneVer.setPolicyId(srcVer.getPolicyId());
        cloneVer.setStatus("DRAFT");
        cloneVer.setCreatedAt(now);
        examVersionRepository.save(cloneVer);

        List<ExamVersionQuestionEntity> srcQs = evqRepository
                .findByExamVersionIdAndVariantCodeOrderByDisplayOrderAsc(srcVer.getId(), "M01");
        Map<UUID, List<ExamQuestionOptionEntity>> srcOpts = groupOptionsByEvq(
                srcQs.stream().map(ExamVersionQuestionEntity::getId).toList()
        );
        for (ExamVersionQuestionEntity sq : srcQs) {
            ExamVersionQuestionEntity cq = new ExamVersionQuestionEntity();
            cq.setId(UUID.randomUUID());
            cq.setExamVersionId(cloneVer.getId());
            cq.setSourceQuestionId(sq.getSourceQuestionId());
            cq.setSourceQuestionVersionId(sq.getSourceQuestionVersionId());
            cq.setContentSnapshot(sq.getContentSnapshot());
            cq.setExplanationSnapshot(sq.getExplanationSnapshot());
            cq.setQuestionType(sq.getQuestionType());
            cq.setPoints(sq.getPoints());
            cq.setDisplayOrder(sq.getDisplayOrder());
            cq.setVariantCode("M01");
            evqRepository.save(cq);

            for (ExamQuestionOptionEntity so : srcOpts.getOrDefault(sq.getId(), List.of())) {
                ExamQuestionOptionEntity co = new ExamQuestionOptionEntity();
                co.setId(UUID.randomUUID());
                co.setExamVersionQuestionId(cq.getId());
                co.setSourceOptionId(so.getSourceOptionId());
                co.setLabelSnapshot(so.getLabelSnapshot());
                co.setCorrect(so.isCorrect());
                co.setDisplayOrder(so.getDisplayOrder());
                eqoRepository.save(co);
            }
        }

        auditService.record("EXAM_CLONE", "EXAM", clone.getId().toString(), null,
                Map.of("sourceExamId", src.getId()),
                Map.of("newCode", clone.getCode(), "newTitle", clone.getTitle()));
        return toDetailResponse(clone, cloneVer, "M01");
    }

    @Transactional
    public ExamSummaryResponse archiveExam(UUID examId, ArchiveExamRequest req) {
        ExamEntity exam = findExamOrThrow(examId);
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        enforceEditScope(exam, actor);

        String beforeStatus = exam.getStatus();
        exam.setStatus("ARCHIVED");
        exam.setUpdatedAt(Instant.now());
        examRepository.save(exam);

        auditService.record("EXAM_ARCHIVE", "EXAM", exam.getId().toString(), req.reason().trim(),
                Map.of("status", beforeStatus),
                Map.of("status", "ARCHIVED"));
        return toSummaryResponse(exam);
    }

    // =========================================================================
    // INTERNAL HELPERS
    // =========================================================================

    private record ResolvedQuestionPick(QuestionEntity question, QuestionVersionEntity version, BigDecimal points) {}

    private List<ResolvedQuestionPick> resolveQuestionPicks(
            UUID subjectId,
            List<ExamQuestionInput> manualItems,
            List<BlueprintRule> blueprintRules,
            UUID templateId
    ) {
        List<BlueprintRule> effectiveRules = blueprintRules;
        if ((effectiveRules == null || effectiveRules.isEmpty()) && templateId != null) {
            ExamTemplateEntity tpl = templateRepository.findById(templateId)
                    .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam template not found"));
            effectiveRules = deserializeRules(tpl.getBlueprintJson());
        }

        if (manualItems != null && !manualItems.isEmpty()) {
            List<ResolvedQuestionPick> picks = new ArrayList<>();
            Set<UUID> seen = new HashSet<>();
            for (ExamQuestionInput item : manualItems) {
                if (!seen.add(item.questionId())) {
                    continue;
                }
                QuestionEntity q = questionRepository.findById(item.questionId())
                        .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Question not found: " + item.questionId()));
                if (!q.getSubjectId().equals(subjectId)) {
                    throw new AppException(ErrorCode.VALIDATION_FAILED, "Question does not belong to exam subject");
                }
                if ("ARCHIVED".equals(q.getStatus())) {
                    throw new AppException(ErrorCode.VALIDATION_FAILED, "Archived question cannot be added to an exam");
                }
                QuestionVersionEntity qv = questionVersionRepository.findByQuestionIdAndVersionNo(q.getId(), q.getCurrentVersionNo())
                        .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Question version not found"));
                BigDecimal pts = item.points() != null ? item.points() : qv.getPoints();
                picks.add(new ResolvedQuestionPick(q, qv, pts));
            }
            return picks;
        }

        if (effectiveRules != null && !effectiveRules.isEmpty()) {
            validateBlueprintRules(effectiveRules);
            List<QuestionEntity> pool = questionRepository.findBySubjectIdAndStatus(subjectId, "ACTIVE");
            List<ResolvedQuestionPick> picks = new ArrayList<>();
            Set<UUID> usedIds = new HashSet<>();
            Random rng = new Random();

            for (BlueprintRule rule : effectiveRules) {
                String cleanDiff = trimToNull(rule.difficulty());
                List<QuestionEntity> candidates = new ArrayList<>();
                for (QuestionEntity q : pool) {
                    if (usedIds.contains(q.getId())) continue;
                    if (rule.categoryId() != null && !rule.categoryId().equals(q.getCategoryId())) continue;
                    if (cleanDiff != null && !cleanDiff.equalsIgnoreCase(q.getDifficulty())) continue;
                    candidates.add(q);
                }
                if (candidates.size() < rule.count()) {
                    throw new AppException(ErrorCode.INSUFFICIENT_QUESTIONS,
                            "Not enough active questions in bank for blueprint rule (needed " + rule.count() + ", found " + candidates.size() + ")");
                }
                Collections.shuffle(candidates, rng);
                for (int i = 0; i < rule.count(); i++) {
                    QuestionEntity chosen = candidates.get(i);
                    usedIds.add(chosen.getId());
                    QuestionVersionEntity qv = questionVersionRepository.findByQuestionIdAndVersionNo(chosen.getId(), chosen.getCurrentVersionNo())
                            .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Question version not found"));
                    BigDecimal pts = rule.pointsEach() != null ? rule.pointsEach() : qv.getPoints();
                    picks.add(new ResolvedQuestionPick(chosen, qv, pts));
                }
            }
            return picks;
        }

        return List.of();
    }

    private BigDecimal writeVariantSnapshot(UUID examVersionId, String variantCode, List<ResolvedQuestionPick> picks) {
        BigDecimal totalPoints = BigDecimal.ZERO;
        int order = 1;
        for (ResolvedQuestionPick pick : picks) {
            saveQuestionSnapshotRow(examVersionId, variantCode, order++, pick.question(), pick.version(), pick.points());
            totalPoints = totalPoints.add(pick.points());
        }
        return totalPoints;
    }

    private void saveQuestionSnapshotRow(
            UUID examVersionId,
            String variantCode,
            int displayOrder,
            QuestionEntity q,
            QuestionVersionEntity qv,
            BigDecimal points
    ) {
        ExamVersionQuestionEntity evq = new ExamVersionQuestionEntity();
        evq.setId(UUID.randomUUID());
        evq.setExamVersionId(examVersionId);
        evq.setSourceQuestionId(q.getId());
        evq.setSourceQuestionVersionId(qv.getId());
        evq.setContentSnapshot(qv.getContentText());
        evq.setExplanationSnapshot(qv.getExplanationText());
        evq.setQuestionType(q.getQuestionType());
        evq.setPoints(points);
        evq.setDisplayOrder(displayOrder);
        evq.setVariantCode(variantCode);
        evqRepository.save(evq);

        List<QuestionOptionVersionEntity> qOpts = questionOptionVersionRepository.findByQuestionVersionIdOrderBySortOrderAsc(qv.getId());
        int optOrder = 1;
        for (QuestionOptionVersionEntity qov : qOpts) {
            ExamQuestionOptionEntity eqo = new ExamQuestionOptionEntity();
            eqo.setId(UUID.randomUUID());
            eqo.setExamVersionQuestionId(evq.getId());
            eqo.setSourceOptionId(qov.getOptionId());
            eqo.setLabelSnapshot(qov.getLabelText());
            eqo.setCorrect(qov.isCorrect());
            eqo.setDisplayOrder(optOrder++);
            eqoRepository.save(eqo);
        }
    }

    private ExamEntity findExamOrThrow(UUID id) {
        return examRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam not found"));
    }

    private void enforceEditScope(ExamEntity exam, ExamGuardPrincipal actor) {
        if (!actor.hasRole("ADMIN") && !exam.getOwnerId().equals(actor.userId())) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "Only exam owner or ADMIN can modify this exam");
        }
    }

    private UUID resolvePolicyId(UUID requestedId) {
        if (requestedId != null) {
            if (!policyRepository.existsById(requestedId)) {
                throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam policy not found");
            }
            return requestedId;
        }
        return policyRepository.findAllByOrderByCreatedAtAsc().stream()
                .findFirst()
                .map(ExamPolicyEntity::getId)
                .orElse(null);
    }

    private ExamSummaryResponse toSummaryResponse(ExamEntity exam) {
        List<ExamVersionEntity> versions = examVersionRepository.findByExamIdOrderByVersionNoDesc(exam.getId());
        ExamVersionEntity currentVer = versions.stream()
                .filter(v -> v.getVersionNo() == exam.getCurrentVersionNo())
                .findFirst()
                .orElse(null);
        UUID publishedVersionId = versions.stream()
                .filter(v -> "PUBLISHED".equals(v.getStatus()))
                .map(ExamVersionEntity::getId)
                .findFirst()
                .orElse(null);
        int qCount = currentVer != null
                ? (int) evqRepository.countByExamVersionIdAndVariantCode(currentVer.getId(), "M01")
                : 0;
        return new ExamSummaryResponse(
                exam.getId(),
                exam.getSubjectId(),
                exam.getCode(),
                exam.getTitle(),
                exam.getDescription(),
                exam.getCurrentVersionNo(),
                currentVer != null ? currentVer.getStatus() : exam.getStatus(),
                publishedVersionId,
                exam.getStatus(),
                currentVer != null ? currentVer.getDurationMinutes() : 60,
                currentVer != null ? currentVer.getTotalPoints() : BigDecimal.ZERO,
                currentVer != null ? currentVer.getPassingScore() : BigDecimal.ZERO,
                currentVer != null ? currentVer.getVariantCount() : 1,
                qCount,
                currentVer != null ? currentVer.getPolicyId() : null,
                exam.getOwnerId(),
                exam.getCreatedAt(),
                exam.getUpdatedAt()
        );
    }

    private ExamDetailResponse toDetailResponse(ExamEntity exam, ExamVersionEntity activeVer, String variantCode) {
        List<ExamVersionEntity> allVers = examVersionRepository.findByExamIdOrderByVersionNoDesc(exam.getId());
        List<ExamVersionQuestionEntity> allVariantRows = evqRepository
                .findByExamVersionIdOrderByVariantCodeAscDisplayOrderAsc(activeVer.getId());
        List<String> variants = allVariantRows.stream()
                .map(ExamVersionQuestionEntity::getVariantCode)
                .distinct()
                .toList();
        if (variants.isEmpty()) {
            variants = List.of("M01");
        }
        String effectiveVariant = variants.contains(variantCode) ? variantCode : variants.get(0);

        List<ExamVersionQuestionEntity> variantQuestions = allVariantRows.stream()
                .filter(q -> q.getVariantCode().equals(effectiveVariant))
                .toList();
        Map<UUID, List<ExamQuestionOptionEntity>> optsByEvq = groupOptionsByEvq(
                variantQuestions.stream().map(ExamVersionQuestionEntity::getId).toList()
        );

        List<ExamQuestionView> questionViews = variantQuestions.stream().map(q -> {
            List<ExamOptionView> optViews = optsByEvq.getOrDefault(q.getId(), List.of()).stream()
                    .map(o -> new ExamOptionView(o.getId(), o.getSourceOptionId(), o.getLabelSnapshot(), o.isCorrect(), o.getDisplayOrder()))
                    .toList();
            return new ExamQuestionView(
                    q.getId(),
                    q.getSourceQuestionId(),
                    q.getSourceQuestionVersionId(),
                    q.getContentSnapshot(),
                    q.getExplanationSnapshot(),
                    q.getQuestionType(),
                    q.getPoints(),
                    q.getDisplayOrder(),
                    q.getVariantCode(),
                    optViews,
                    loadAttachments(q.getSourceQuestionVersionId())
            );
        }).toList();

        PolicyResponse policy = activeVer.getPolicyId() != null
                ? policyRepository.findById(activeVer.getPolicyId()).map(this::toPolicyResponse).orElse(null)
                : null;

        return new ExamDetailResponse(
                exam.getId(),
                exam.getSubjectId(),
                exam.getCode(),
                exam.getTitle(),
                exam.getDescription(),
                exam.getCurrentVersionNo(),
                exam.getStatus(),
                exam.getOwnerId(),
                toVersionSummary(activeVer),
                policy,
                variants,
                questionViews,
                allVers.stream().map(this::toVersionSummary).toList(),
                exam.getCreatedAt(),
                exam.getUpdatedAt()
        );
    }

    private ExamVersionSummary toVersionSummary(ExamVersionEntity v) {
        return new ExamVersionSummary(
                v.getId(),
                v.getVersionNo(),
                v.getTitleSnapshot(),
                v.getDurationMinutes(),
                v.getTotalPoints(),
                v.getPassingScore(),
                v.isShuffleQuestions(),
                v.isShuffleOptions(),
                v.getVariantCount(),
                v.getPolicyId(),
                v.getStatus(),
                v.getPublishedAt(),
                v.getCreatedAt()
        );
    }

    private PolicyResponse toPolicyResponse(ExamPolicyEntity p) {
        return new PolicyResponse(
                p.getId(),
                p.getName(),
                p.isAllowBackNavigation(),
                p.isAllowReviewBeforeSubmit(),
                p.isRequireFaceVerification(),
                p.isRequireLiveness(),
                p.isEnableContinuousAi(),
                p.getAiCheckIntervalSeconds(),
                p.isEnableBrowserMonitoring(),
                p.isRequireFullscreen(),
                p.isAllowReconnectResume(),
                p.getMaxReconnectGraceSeconds(),
                p.isAutoSubmitOnTimeout(),
                p.getResultReleaseMode(),
                p.isCaptureEvidenceOnAlert(),
                p.getCreatedAt()
        );
    }

    private void applyPolicyFields(ExamPolicyEntity entity, PolicyRequest req, String mode) {
        entity.setName(req.name().trim());
        entity.setAllowBackNavigation(req.allowBackNavigation());
        entity.setAllowReviewBeforeSubmit(req.allowReviewBeforeSubmit());
        entity.setRequireFaceVerification(req.requireFaceVerification());
        entity.setRequireLiveness(req.requireLiveness());
        entity.setEnableContinuousAi(req.enableContinuousAi());
        entity.setAiCheckIntervalSeconds(req.aiCheckIntervalSeconds());
        entity.setEnableBrowserMonitoring(req.enableBrowserMonitoring());
        entity.setRequireFullscreen(req.requireFullscreen());
        entity.setAllowReconnectResume(req.allowReconnectResume());
        entity.setMaxReconnectGraceSeconds(req.maxReconnectGraceSeconds());
        entity.setAutoSubmitOnTimeout(req.autoSubmitOnTimeout());
        entity.setResultReleaseMode(mode);
        entity.setCaptureEvidenceOnAlert(req.captureEvidenceOnAlert());
    }

    private TemplateResponse toTemplateResponse(ExamTemplateEntity t) {
        return new TemplateResponse(
                t.getId(),
                t.getSubjectId(),
                t.getName(),
                deserializeRules(t.getBlueprintJson()),
                t.getDefaultDurationMinutes(),
                t.getStatus(),
                t.getCreatedAt()
        );
    }

    private Map<UUID, List<ExamQuestionOptionEntity>> groupOptionsByEvq(List<UUID> evqIds) {
        if (evqIds == null || evqIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<ExamQuestionOptionEntity>> map = new HashMap<>();
        for (ExamQuestionOptionEntity opt : eqoRepository.findByExamVersionQuestionIdInOrderByDisplayOrderAsc(evqIds)) {
            map.computeIfAbsent(opt.getExamVersionQuestionId(), k -> new ArrayList<>()).add(opt);
        }
        return map;
    }

    private List<AttachmentView> loadAttachments(UUID questionVersionId) {
        return questionAttachmentRepository.findByQuestionVersionIdOrderByCreatedAtAsc(questionVersionId).stream()
                .map(a -> new AttachmentView(a.getId(), a.getFileName(), a.getMimeType(), a.getSizeBytes(), a.getCreatedAt()))
                .toList();
    }

    private String validateReleaseMode(String raw) {
        String val = raw != null ? raw.trim().toUpperCase(Locale.ROOT) : "";
        if (!VALID_RELEASE_MODES.contains(val)) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Unsupported resultReleaseMode");
        }
        return val;
    }

    private void validateBlueprintRules(List<BlueprintRule> rules) {
        for (BlueprintRule r : rules) {
            if (r.difficulty() != null && !r.difficulty().isBlank()) {
                if (!VALID_DIFFICULTIES.contains(r.difficulty().trim().toUpperCase(Locale.ROOT))) {
                    throw new AppException(ErrorCode.VALIDATION_FAILED, "Invalid blueprint difficulty: " + r.difficulty());
                }
            }
        }
    }

    private String serializeRules(List<BlueprintRule> rules) {
        try {
            return objectMapper.writeValueAsString(rules);
        } catch (Exception ex) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Failed to serialize blueprint rules", ex);
        }
    }

    private List<BlueprintRule> deserializeRules(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private static void diffMeta(List<MetadataDiff> list, String field, String fromVal, String toVal) {
        if (!Objects.equals(fromVal, toVal)) {
            list.add(new MetadataDiff(field, fromVal, toVal));
        }
    }

    private static boolean optionsEqual(List<ExamQuestionOptionEntity> a, List<ExamQuestionOptionEntity> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            ExamQuestionOptionEntity oa = a.get(i);
            ExamQuestionOptionEntity ob = b.get(i);
            if (!Objects.equals(oa.getLabelSnapshot(), ob.getLabelSnapshot()) || oa.isCorrect() != ob.isCorrect()) {
                return false;
            }
        }
        return true;
    }

    private static String trimToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }
}
