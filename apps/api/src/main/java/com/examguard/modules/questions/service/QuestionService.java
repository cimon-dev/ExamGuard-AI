package com.examguard.modules.questions.service;

import com.examguard.common.dto.PageResponse;
import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.common.storage.MinioStorageService;
import com.examguard.modules.audit.service.AuditService;
import com.examguard.modules.organization.repository.SubjectRepository;
import com.examguard.modules.questions.dto.QuestionDtos.*;
import com.examguard.modules.questions.entity.*;
import com.examguard.modules.questions.repository.*;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.SecurityUtils;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Subquery;
import org.apache.poi.ss.usermodel.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

@Service
public class QuestionService {

    private static final Set<String> VALID_TYPES = Set.of("SINGLE_CHOICE", "MULTIPLE_CHOICE", "TRUE_FALSE");
    private static final Set<String> VALID_DIFFICULTIES = Set.of("EASY", "MEDIUM", "HARD");

    private final QuestionCategoryRepository categoryRepository;
    private final QuestionRepository questionRepository;
    private final QuestionVersionRepository versionRepository;
    private final QuestionOptionRepository optionRepository;
    private final QuestionOptionVersionRepository optionVersionRepository;
    private final QuestionTagRepository tagRepository;
    private final QuestionAttachmentRepository attachmentRepository;
    private final SubjectRepository subjectRepository;
    private final MinioStorageService storageService;
    private final AuditService auditService;

    public QuestionService(
            QuestionCategoryRepository categoryRepository,
            QuestionRepository questionRepository,
            QuestionVersionRepository versionRepository,
            QuestionOptionRepository optionRepository,
            QuestionOptionVersionRepository optionVersionRepository,
            QuestionTagRepository tagRepository,
            QuestionAttachmentRepository attachmentRepository,
            SubjectRepository subjectRepository,
            MinioStorageService storageService,
            AuditService auditService
    ) {
        this.categoryRepository = categoryRepository;
        this.questionRepository = questionRepository;
        this.versionRepository = versionRepository;
        this.optionRepository = optionRepository;
        this.optionVersionRepository = optionVersionRepository;
        this.tagRepository = tagRepository;
        this.attachmentRepository = attachmentRepository;
        this.subjectRepository = subjectRepository;
        this.storageService = storageService;
        this.auditService = auditService;
    }

    // --- Categories ---
    @Transactional(readOnly = true)
    public List<CategoryResponse> listCategories(UUID subjectId) {
        List<QuestionCategoryEntity> list = subjectId != null
                ? categoryRepository.findBySubjectIdOrderByCodeAsc(subjectId)
                : categoryRepository.findAllByOrderByCodeAsc();
        return list.stream()
                .map(c -> new CategoryResponse(c.getId(), c.getSubjectId(), c.getParentId(), c.getCode(), c.getName(), c.getStatus()))
                .toList();
    }

    @Transactional
    public CategoryResponse createCategory(CategoryRequest req) {
        if (!subjectRepository.existsById(req.subjectId())) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Subject not found");
        }
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        if (categoryRepository.existsBySubjectIdAndCodeIgnoreCase(req.subjectId(), code)) {
            throw new AppException(ErrorCode.DUPLICATE_RESOURCE, "Category code exists");
        }
        QuestionCategoryEntity e = new QuestionCategoryEntity();
        e.setId(UUID.randomUUID());
        e.setSubjectId(req.subjectId());
        e.setParentId(req.parentId());
        e.setCode(code);
        e.setName(req.name().trim());
        e.setStatus("ACTIVE");
        QuestionCategoryEntity saved = categoryRepository.save(e);
        CategoryResponse resp = new CategoryResponse(saved.getId(), saved.getSubjectId(), saved.getParentId(), saved.getCode(), saved.getName(), saved.getStatus());
        auditService.record("QUESTION_CATEGORY_CREATE", "QUESTION_CATEGORY", saved.getId().toString(), null, null, resp);
        return resp;
    }

    // --- Questions ---
    @Transactional(readOnly = true)
    public PageResponse<QuestionResponse> search(
            UUID subjectId,
            UUID categoryId,
            String difficulty,
            String questionType,
            String status,
            String q,
            String tag,
            int page,
            int size
    ) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);
        String cleanDiff = trimToNull(difficulty);
        String cleanType = trimToNull(questionType);
        String cleanStatus = trimToNull(status);
        String qLike = trimToNull(q) != null ? "%" + q.trim().toLowerCase(Locale.ROOT) + "%" : null;
        String cleanTag = trimToNull(tag);

        Specification<QuestionEntity> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (subjectId != null) predicates.add(cb.equal(root.get("subjectId"), subjectId));
            if (categoryId != null) predicates.add(cb.equal(root.get("categoryId"), categoryId));
            if (cleanDiff != null) predicates.add(cb.equal(root.get("difficulty"), cleanDiff.toUpperCase(Locale.ROOT)));
            if (cleanType != null) predicates.add(cb.equal(root.get("questionType"), cleanType.toUpperCase(Locale.ROOT)));
            if (cleanStatus != null) predicates.add(cb.equal(root.get("status"), cleanStatus.toUpperCase(Locale.ROOT)));
            if (qLike != null) {
                Subquery<UUID> sub = cq.subquery(UUID.class);
                var qv = sub.from(QuestionVersionEntity.class);
                sub.select(qv.get("questionId"))
                        .where(
                                cb.equal(qv.get("questionId"), root.get("id")),
                                cb.equal(qv.get("versionNo"), root.get("currentVersionNo")),
                                cb.like(cb.lower(qv.get("contentText")), qLike)
                        );
                predicates.add(cb.exists(sub));
            }
            if (cleanTag != null) {
                Subquery<UUID> sub = cq.subquery(UUID.class);
                var qt = sub.from(QuestionTagEntity.class);
                sub.select(qt.get("questionId"))
                        .where(
                                cb.equal(qt.get("questionId"), root.get("id")),
                                cb.equal(cb.lower(qt.get("tagName")), cleanTag.toLowerCase(Locale.ROOT))
                        );
                predicates.add(cb.exists(sub));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        return PageResponse.from(
                questionRepository.findAll(spec, PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "updatedAt"))),
                this::buildResponse
        );
    }

    @Transactional(readOnly = true)
    public QuestionResponse getById(UUID id) {
        QuestionEntity q = questionRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Question not found"));
        return buildResponse(q);
    }

    @Transactional
    public QuestionResponse create(CreateQuestionRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        if (!subjectRepository.existsById(req.subjectId())) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Subject not found");
        }
        validateCategoryForSubject(req.categoryId(), req.subjectId());
        String type = normalizeAndValidateType(req.questionType());
        String diff = normalizeAndValidateDifficulty(req.difficulty());
        validateOptionsForType(type, req.options());

        Instant now = Instant.now();
        QuestionEntity q = new QuestionEntity();
        q.setId(UUID.randomUUID());
        q.setSubjectId(req.subjectId());
        q.setCategoryId(req.categoryId());
        q.setQuestionType(type);
        q.setDifficulty(diff);
        q.setCurrentVersionNo(1);
        q.setDefaultPoints(req.points());
        q.setStatus("ACTIVE");
        q.setOwnerId(actor.userId());
        q.setCreatedAt(now);
        q.setUpdatedAt(now);
        questionRepository.save(q);

        QuestionVersionEntity ver = new QuestionVersionEntity();
        ver.setId(UUID.randomUUID());
        ver.setQuestionId(q.getId());
        ver.setVersionNo(1);
        ver.setContentText(req.contentText().trim());
        ver.setExplanationText(trimToNull(req.explanationText()));
        ver.setPoints(req.points());
        ver.setCreatedBy(actor.userId());
        ver.setCreatedAt(now);
        versionRepository.save(ver);

        saveNewOptionsAndVersions(q.getId(), ver.getId(), req.options());
        saveTags(q.getId(), req.tags());

        QuestionResponse resp = buildResponse(q);
        auditService.record("QUESTION_CREATE", "QUESTION", q.getId().toString(), null, null, resp);
        return resp;
    }

    @Transactional
    public QuestionResponse update(UUID id, UpdateQuestionRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        QuestionEntity q = questionRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Question not found"));
        enforceEditScope(q, actor);
        validateCategoryForSubject(req.categoryId(), q.getSubjectId());

        String type = normalizeAndValidateType(req.questionType());
        String diff = normalizeAndValidateDifficulty(req.difficulty());
        validateOptionsForType(type, req.options());

        QuestionResponse before = buildResponse(q);
        QuestionVersionEntity prevVer = versionRepository.findByQuestionIdAndVersionNo(q.getId(), q.getCurrentVersionNo()).orElse(null);
        Instant now = Instant.now();
        int nextVersionNo = q.getCurrentVersionNo() + 1;

        q.setCategoryId(req.categoryId());
        q.setQuestionType(type);
        q.setDifficulty(diff);
        q.setDefaultPoints(req.points());
        q.setCurrentVersionNo(nextVersionNo);
        q.setUpdatedAt(now);
        questionRepository.save(q);

        QuestionVersionEntity nextVer = new QuestionVersionEntity();
        nextVer.setId(UUID.randomUUID());
        nextVer.setQuestionId(q.getId());
        nextVer.setVersionNo(nextVersionNo);
        nextVer.setContentText(req.contentText().trim());
        nextVer.setExplanationText(trimToNull(req.explanationText()));
        nextVer.setPoints(req.points());
        nextVer.setCreatedBy(actor.userId());
        nextVer.setCreatedAt(now);
        versionRepository.save(nextVer);

        // Preserve existing option IDs when provided, create new option rows otherwise
        Map<UUID, QuestionOptionEntity> existingOptions = new HashMap<>();
        for (QuestionOptionEntity opt : optionRepository.findByQuestionIdOrderBySortOrderAsc(q.getId())) {
            existingOptions.put(opt.getId(), opt);
        }

        int order = 0;
        for (OptionInput oi : req.options()) {
            QuestionOptionEntity optEntity;
            if (oi.optionId() != null && existingOptions.containsKey(oi.optionId())) {
                optEntity = existingOptions.get(oi.optionId());
                optEntity.setSortOrder(order);
                optEntity.setActive(true);
                optionRepository.save(optEntity);
            } else {
                optEntity = new QuestionOptionEntity();
                optEntity.setId(UUID.randomUUID());
                optEntity.setQuestionId(q.getId());
                optEntity.setSortOrder(order);
                optEntity.setActive(true);
                optionRepository.save(optEntity);
            }
            QuestionOptionVersionEntity ov = new QuestionOptionVersionEntity();
            ov.setId(UUID.randomUUID());
            ov.setQuestionVersionId(nextVer.getId());
            ov.setOptionId(optEntity.getId());
            ov.setLabelText(oi.labelText().trim());
            ov.setCorrect(oi.correct());
            ov.setSortOrder(order);
            optionVersionRepository.save(ov);
            order++;
        }

        // Preserve existing attachments on the new immutable version by copying MinIO objects to new keys
        if (prevVer != null) {
            for (QuestionAttachmentEntity oldAtt : attachmentRepository.findByQuestionVersionIdOrderByCreatedAtAsc(prevVer.getId())) {
                byte[] attBytes = storageService.getObjectBytes(storageService.getAttachmentsBucket(), oldAtt.getObjectKey());
                String ext = switch (oldAtt.getMimeType().toLowerCase(Locale.ROOT)) {
                    case "image/png" -> "png";
                    case "image/webp" -> "webp";
                    default -> "jpg";
                };
                UUID newAttId = UUID.randomUUID();
                String newKey = "questions/" + nextVer.getId() + "/" + newAttId + "." + ext;
                storageService.putPrivateObject(storageService.getAttachmentsBucket(), newKey, attBytes, oldAtt.getMimeType());

                QuestionAttachmentEntity copyAtt = new QuestionAttachmentEntity();
                copyAtt.setId(newAttId);
                copyAtt.setQuestionVersionId(nextVer.getId());
                copyAtt.setObjectKey(newKey);
                copyAtt.setFileName(oldAtt.getFileName());
                copyAtt.setMimeType(oldAtt.getMimeType());
                copyAtt.setSizeBytes(oldAtt.getSizeBytes());
                copyAtt.setCreatedAt(now);
                attachmentRepository.save(copyAtt);
            }
        }
        tagRepository.deleteByQuestionId(q.getId());
        tagRepository.flush();
        saveTags(q.getId(), req.tags());

        QuestionResponse after = buildResponse(q);
        auditService.record("QUESTION_UPDATE_VERSION", "QUESTION", q.getId().toString(), null, before, after);
        return after;
    }

    @Transactional(readOnly = true)
    public List<QuestionVersionView> listVersions(UUID questionId) {
        if (!questionRepository.existsById(questionId)) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Question not found");
        }
        return versionRepository.findByQuestionIdOrderByVersionNoDesc(questionId).stream()
                .map(v -> new QuestionVersionView(
                        v.getId(),
                        v.getVersionNo(),
                        v.getContentText(),
                        v.getExplanationText(),
                        v.getPoints(),
                        loadOptionViews(v.getId()),
                        loadAttachmentViews(v.getId()),
                        v.getCreatedBy(),
                        v.getCreatedAt()
                ))
                .toList();
    }

    @Transactional
    public QuestionResponse cloneQuestion(UUID id) {
        QuestionResponse src = getById(id);
        List<OptionInput> opts = src.options().stream()
                .map(o -> new OptionInput(null, o.labelText(), o.correct()))
                .toList();
        return create(new CreateQuestionRequest(
                src.subjectId(),
                src.categoryId(),
                src.questionType(),
                src.difficulty(),
                src.points(),
                src.contentText() + " (Bản sao)",
                src.explanationText(),
                opts,
                src.tags()
        ));
    }

    @Transactional
    public QuestionResponse archive(UUID id, ArchiveQuestionRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        QuestionEntity q = questionRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Question not found"));
        enforceEditScope(q, actor);
        String prevStatus = q.getStatus();
        q.setStatus("ARCHIVED");
        q.setUpdatedAt(Instant.now());
        questionRepository.save(q);
        auditService.record("QUESTION_ARCHIVE", "QUESTION", id.toString(), req.reason().trim(),
                Map.of("status", prevStatus), Map.of("status", "ARCHIVED"));
        return buildResponse(q);
    }

    // --- MinIO Image Attachment ---
    @Transactional
    public AttachmentView uploadAttachment(UUID questionId, MultipartFile file) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        QuestionEntity q = questionRepository.findById(questionId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Question not found"));
        enforceEditScope(q, actor);

        QuestionVersionEntity ver = versionRepository.findByQuestionIdAndVersionNo(q.getId(), q.getCurrentVersionNo())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Question version not found"));

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (Exception ex) {
            throw new AppException(ErrorCode.INVALID_FILE_TYPE, "Failed to read upload bytes", ex);
        }
        String contentType = file.getContentType();
        storageService.validateImageBytes(bytes, contentType);

        String ext = switch (contentType.toLowerCase(Locale.ROOT)) {
            case "image/png" -> "png";
            case "image/webp" -> "webp";
            default -> "jpg";
        };
        UUID attId = UUID.randomUUID();
        String objectKey = "questions/" + ver.getId() + "/" + attId + "." + ext;
        storageService.putPrivateObject(storageService.getAttachmentsBucket(), objectKey, bytes, contentType);

        QuestionAttachmentEntity entity = new QuestionAttachmentEntity();
        entity.setId(attId);
        entity.setQuestionVersionId(ver.getId());
        entity.setObjectKey(objectKey);
        entity.setFileName(file.getOriginalFilename() != null ? file.getOriginalFilename() : attId + "." + ext);
        entity.setMimeType(contentType);
        entity.setSizeBytes(bytes.length);
        entity.setCreatedAt(Instant.now());
        attachmentRepository.save(entity);

        auditService.record("QUESTION_ATTACHMENT_UPLOAD", "QUESTION", questionId.toString(), null, null,
                Map.of("attachmentId", attId.toString(), "mimeType", contentType, "sizeBytes", bytes.length));
        return new AttachmentView(entity.getId(), entity.getFileName(), entity.getMimeType(), entity.getSizeBytes(), entity.getCreatedAt());
    }

    @Transactional(readOnly = true)
    public LoadedAttachment downloadAttachment(UUID attachmentId) {
        QuestionAttachmentEntity entity = attachmentRepository.findById(attachmentId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attachment not found"));
        byte[] bytes = storageService.getObjectBytes(storageService.getAttachmentsBucket(), entity.getObjectKey());
        return new LoadedAttachment(bytes, entity.getMimeType(), entity.getFileName());
    }

    public record LoadedAttachment(byte[] bytes, String mimeType, String fileName) {}

    // --- Bulk CSV/XLSX Import & CSV Export ---
    // Columns: contentText,questionType,difficulty,points,optionA,optionB,optionC,optionD,correctIndexes(1-based e.g. 1 or 1;3),explanation,tags(;)
    @Transactional
    public QuestionImportResult importQuestions(UUID subjectId, UUID categoryId, MultipartFile file) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        if (!subjectRepository.existsById(subjectId)) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Subject not found");
        }
        if (file == null || file.isEmpty()) {
            throw new AppException(ErrorCode.INVALID_IMPORT_FILE, "Empty file");
        }
        String lower = Optional.ofNullable(file.getOriginalFilename()).orElse("").toLowerCase(Locale.ROOT);
        List<String[]> rows = parseImportRows(file, lower);

        List<ImportErrorItem> errors = new ArrayList<>();
        int total = 0;
        int imported = 0;
        Instant now = Instant.now();

        List<QuestionEntity> qBatch = new ArrayList<>();
        List<QuestionVersionEntity> vBatch = new ArrayList<>();
        List<QuestionOptionEntity> oBatch = new ArrayList<>();
        List<QuestionOptionVersionEntity> ovBatch = new ArrayList<>();
        List<QuestionTagEntity> tBatch = new ArrayList<>();

        for (int i = 1; i < rows.size(); i++) {
            String[] cols = rows.get(i);
            if (isBlankRow(cols)) continue;
            total++;
            int rowNum = i + 1;

            String content = col(cols, 0);
            String type = col(cols, 1).isEmpty() ? "SINGLE_CHOICE" : col(cols, 1).toUpperCase(Locale.ROOT);
            String diff = col(cols, 2).isEmpty() ? "MEDIUM" : col(cols, 2).toUpperCase(Locale.ROOT);
            String ptsStr = col(cols, 3).isEmpty() ? "1.0" : col(cols, 3);
            String optA = col(cols, 4);
            String optB = col(cols, 5);
            String optC = col(cols, 6);
            String optD = col(cols, 7);
            String correctRaw = col(cols, 8);
            String explanation = col(cols, 9);
            String tagsRaw = col(cols, 10);

            if (content.isEmpty()) {
                errors.add(new ImportErrorItem(rowNum, "contentText", "REQUIRED"));
                continue;
            }
            if (!VALID_TYPES.contains(type)) {
                errors.add(new ImportErrorItem(rowNum, "questionType", "INVALID_VALUE"));
                continue;
            }
            if (!VALID_DIFFICULTIES.contains(diff)) {
                errors.add(new ImportErrorItem(rowNum, "difficulty", "INVALID_VALUE"));
                continue;
            }
            BigDecimal pts;
            try {
                pts = new BigDecimal(ptsStr);
                if (pts.compareTo(BigDecimal.ZERO) <= 0) throw new NumberFormatException();
            } catch (NumberFormatException ex) {
                errors.add(new ImportErrorItem(rowNum, "points", "INVALID_VALUE"));
                continue;
            }

            List<String> optTexts = new ArrayList<>();
            for (String o : List.of(optA, optB, optC, optD)) {
                if (!o.isEmpty()) optTexts.add(o);
            }
            if (optTexts.size() < 2 || ("TRUE_FALSE".equals(type) && optTexts.size() != 2)) {
                errors.add(new ImportErrorItem(rowNum, "options", "INVALID_VALUE"));
                continue;
            }

            Set<Integer> correctIdx = new HashSet<>();
            boolean badCorrect = false;
            for (String token : correctRaw.split("[;|]")) {
                String t = token.trim();
                if (t.isEmpty()) continue;
                try {
                    int idx = Integer.parseInt(t);
                    if (idx < 1 || idx > optTexts.size()) badCorrect = true;
                    else correctIdx.add(idx);
                } catch (NumberFormatException ex) {
                    badCorrect = true;
                }
            }
            if (badCorrect || correctIdx.isEmpty() || (!"MULTIPLE_CHOICE".equals(type) && correctIdx.size() != 1)) {
                errors.add(new ImportErrorItem(rowNum, "correctIndexes", "INVALID_VALUE"));
                continue;
            }

            UUID qId = UUID.randomUUID();
            UUID vId = UUID.randomUUID();

            QuestionEntity q = new QuestionEntity();
            q.setId(qId);
            q.setSubjectId(subjectId);
            q.setCategoryId(categoryId);
            q.setQuestionType(type);
            q.setDifficulty(diff);
            q.setCurrentVersionNo(1);
            q.setDefaultPoints(pts);
            q.setStatus("ACTIVE");
            q.setOwnerId(actor.userId());
            q.setCreatedAt(now);
            q.setUpdatedAt(now);
            qBatch.add(q);

            QuestionVersionEntity ver = new QuestionVersionEntity();
            ver.setId(vId);
            ver.setQuestionId(qId);
            ver.setVersionNo(1);
            ver.setContentText(content);
            ver.setExplanationText(explanation.isEmpty() ? null : explanation);
            ver.setPoints(pts);
            ver.setCreatedBy(actor.userId());
            ver.setCreatedAt(now);
            vBatch.add(ver);

            for (int k = 0; k < optTexts.size(); k++) {
                UUID oId = UUID.randomUUID();
                QuestionOptionEntity o = new QuestionOptionEntity();
                o.setId(oId);
                o.setQuestionId(qId);
                o.setSortOrder(k);
                o.setActive(true);
                oBatch.add(o);

                QuestionOptionVersionEntity ov = new QuestionOptionVersionEntity();
                ov.setId(UUID.randomUUID());
                ov.setQuestionVersionId(vId);
                ov.setOptionId(oId);
                ov.setLabelText(optTexts.get(k));
                ov.setCorrect(correctIdx.contains(k + 1));
                ov.setSortOrder(k);
                ovBatch.add(ov);
            }

            if (!tagsRaw.isEmpty()) {
                Set<String> seenTags = new HashSet<>();
                for (String tagToken : tagsRaw.split(";")) {
                    String tt = tagToken.trim();
                    if (!tt.isEmpty() && seenTags.add(tt.toLowerCase(Locale.ROOT))) {
                        QuestionTagEntity qt = new QuestionTagEntity();
                        qt.setId(UUID.randomUUID());
                        qt.setQuestionId(qId);
                        qt.setTagName(tt.length() > 64 ? tt.substring(0, 64) : tt);
                        tBatch.add(qt);
                    }
                }
            }
            imported++;
        }

        questionRepository.saveAll(qBatch);
        versionRepository.saveAll(vBatch);
        optionRepository.saveAll(oBatch);
        optionVersionRepository.saveAll(ovBatch);
        tagRepository.saveAll(tBatch);

        auditService.record("QUESTION_IMPORT", "QUESTION", subjectId.toString(), null, null,
                Map.of("totalRows", total, "importedCount", imported, "skippedCount", total - imported));
        return new QuestionImportResult(total, imported, total - imported, errors);
    }

    @Transactional(readOnly = true)
    public String exportCsv(UUID subjectId) {
        PageResponse<QuestionResponse> all = search(subjectId, null, null, null, "ACTIVE", null, null, 0, 100);
        StringBuilder sb = new StringBuilder("contentText,questionType,difficulty,points,optionA,optionB,optionC,optionD,correctIndexes,explanation,tags\n");
        for (QuestionResponse q : all.items()) {
            List<OptionView> opts = q.options();
            List<String> corr = new ArrayList<>();
            for (int i = 0; i < opts.size(); i++) {
                if (opts.get(i).correct()) corr.add(String.valueOf(i + 1));
            }
            sb.append(csvEscape(q.contentText())).append(',')
                    .append(q.questionType()).append(',')
                    .append(q.difficulty()).append(',')
                    .append(q.points()).append(',')
                    .append(csvEscape(opts.size() > 0 ? opts.get(0).labelText() : "")).append(',')
                    .append(csvEscape(opts.size() > 1 ? opts.get(1).labelText() : "")).append(',')
                    .append(csvEscape(opts.size() > 2 ? opts.get(2).labelText() : "")).append(',')
                    .append(csvEscape(opts.size() > 3 ? opts.get(3).labelText() : "")).append(',')
                    .append(String.join(";", corr)).append(',')
                    .append(csvEscape(q.explanationText() != null ? q.explanationText() : "")).append(',')
                    .append(csvEscape(String.join(";", q.tags()))).append('\n');
        }
        return sb.toString();
    }

    // --- Helpers ---
    private void saveNewOptionsAndVersions(UUID questionId, UUID versionId, List<OptionInput> options) {
        int order = 0;
        for (OptionInput oi : options) {
            QuestionOptionEntity o = new QuestionOptionEntity();
            o.setId(UUID.randomUUID());
            o.setQuestionId(questionId);
            o.setSortOrder(order);
            o.setActive(true);
            optionRepository.save(o);

            QuestionOptionVersionEntity ov = new QuestionOptionVersionEntity();
            ov.setId(UUID.randomUUID());
            ov.setQuestionVersionId(versionId);
            ov.setOptionId(o.getId());
            ov.setLabelText(oi.labelText().trim());
            ov.setCorrect(oi.correct());
            ov.setSortOrder(order);
            optionVersionRepository.save(ov);
            order++;
        }
    }

    private void saveTags(UUID questionId, List<String> tags) {
        if (tags == null || tags.isEmpty()) return;
        Set<String> seen = new HashSet<>();
        for (String t : tags) {
            String clean = trimToNull(t);
            if (clean != null && seen.add(clean.toLowerCase(Locale.ROOT))) {
                QuestionTagEntity qt = new QuestionTagEntity();
                qt.setId(UUID.randomUUID());
                qt.setQuestionId(questionId);
                qt.setTagName(clean.length() > 64 ? clean.substring(0, 64) : clean);
                tagRepository.save(qt);
            }
        }
    }

    private QuestionResponse buildResponse(QuestionEntity q) {
        QuestionVersionEntity ver = versionRepository.findByQuestionIdAndVersionNo(q.getId(), q.getCurrentVersionNo())
                .orElse(null);
        List<OptionView> opts = ver != null ? loadOptionViews(ver.getId()) : List.of();
        List<AttachmentView> atts = ver != null ? loadAttachmentViews(ver.getId()) : List.of();
        List<String> tags = tagRepository.findByQuestionIdOrderByTagNameAsc(q.getId()).stream()
                .map(QuestionTagEntity::getTagName)
                .toList();
        return new QuestionResponse(
                q.getId(),
                q.getSubjectId(),
                q.getCategoryId(),
                q.getQuestionType(),
                q.getDifficulty(),
                q.getCurrentVersionNo(),
                ver != null ? ver.getId() : null,
                ver != null ? ver.getPoints() : q.getDefaultPoints(),
                q.getStatus(),
                q.getOwnerId(),
                ver != null ? ver.getContentText() : "",
                ver != null ? ver.getExplanationText() : null,
                opts,
                tags,
                atts,
                q.getCreatedAt(),
                q.getUpdatedAt()
        );
    }

    private List<OptionView> loadOptionViews(UUID versionId) {
        return optionVersionRepository.findByQuestionVersionIdOrderBySortOrderAsc(versionId).stream()
                .map(ov -> new OptionView(ov.getOptionId(), ov.getLabelText(), ov.isCorrect(), ov.getSortOrder()))
                .toList();
    }

    private List<AttachmentView> loadAttachmentViews(UUID versionId) {
        return attachmentRepository.findByQuestionVersionIdOrderByCreatedAtAsc(versionId).stream()
                .map(a -> new AttachmentView(a.getId(), a.getFileName(), a.getMimeType(), a.getSizeBytes(), a.getCreatedAt()))
                .toList();
    }

    private void validateCategoryForSubject(UUID categoryId, UUID subjectId) {
        if (categoryId == null) return;
        QuestionCategoryEntity cat = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Question category not found"));
        if (!cat.getSubjectId().equals(subjectId)) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Category does not belong to the selected subject");
        }
    }

    private void enforceEditScope(QuestionEntity q, ExamGuardPrincipal actor) {
        if (!actor.hasRole("ADMIN") && !q.getOwnerId().equals(actor.userId())) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "Only question owner or ADMIN can modify this question");
        }
    }

    private static String normalizeAndValidateType(String raw) {
        String val = raw != null ? raw.trim().toUpperCase(Locale.ROOT) : "";
        if (!VALID_TYPES.contains(val)) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Unsupported questionType");
        }
        return val;
    }

    private static String normalizeAndValidateDifficulty(String raw) {
        String val = raw != null ? raw.trim().toUpperCase(Locale.ROOT) : "";
        if (!VALID_DIFFICULTIES.contains(val)) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Unsupported difficulty");
        }
        return val;
    }

    private static void validateOptionsForType(String type, List<OptionInput> options) {
        long correctCount = options.stream().filter(OptionInput::correct).count();
        if ("TRUE_FALSE".equals(type) && options.size() != 2) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "TRUE_FALSE requires exactly 2 options");
        }
        if (("SINGLE_CHOICE".equals(type) || "TRUE_FALSE".equals(type)) && correctCount != 1) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "SINGLE_CHOICE/TRUE_FALSE requires exactly 1 correct option");
        }
        if ("MULTIPLE_CHOICE".equals(type) && correctCount < 1) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "MULTIPLE_CHOICE requires at least 1 correct option");
        }
    }

    private List<String[]> parseImportRows(MultipartFile file, String lowerFilename) {
        try {
            if (lowerFilename.endsWith(".xlsx")) {
                List<String[]> rows = new ArrayList<>();
                DataFormatter fmt = new DataFormatter();
                try (Workbook wb = WorkbookFactory.create(file.getInputStream())) {
                    Sheet sheet = wb.getSheetAt(0);
                    for (Row r : sheet) {
                        String[] vals = new String[11];
                        for (int c = 0; c < 11; c++) {
                            Cell cell = r.getCell(c);
                            vals[c] = cell != null ? fmt.formatCellValue(cell).trim() : "";
                        }
                        rows.add(vals);
                    }
                }
                return rows;
            }
            if (lowerFilename.endsWith(".csv")) {
                List<String[]> rows = new ArrayList<>();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line.startsWith("\uFEFF")) line = line.substring(1);
                        List<String> parts = parseCsvLine(line);
                        String[] vals = new String[11];
                        for (int c = 0; c < 11; c++) {
                            vals[c] = c < parts.size() ? parts.get(c).trim() : "";
                        }
                        rows.add(vals);
                    }
                }
                return rows;
            }
            throw new AppException(ErrorCode.INVALID_IMPORT_FILE, "Only CSV/XLSX supported");
        } catch (AppException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new AppException(ErrorCode.INVALID_IMPORT_FILE, "Failed to read question import file", ex);
        }
    }

    private static List<String> parseCsvLine(String line) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    current.append(ch);
                }
            } else {
                if (ch == '"') {
                    inQuotes = true;
                } else if (ch == ',') {
                    result.add(current.toString());
                    current.setLength(0);
                } else {
                    current.append(ch);
                }
            }
        }
        result.add(current.toString());
        return result;
    }

    private static String col(String[] cols, int idx) {
        return idx < cols.length && cols[idx] != null ? cols[idx].trim() : "";
    }

    private static boolean isBlankRow(String[] cols) {
        for (String c : cols) {
            if (c != null && !c.isBlank()) return false;
        }
        return true;
    }

    private static String trimToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    private static String csvEscape(String val) {
        if (val.contains(",") || val.contains("\"") || val.contains("\n")) {
            return "\"" + val.replace("\"", "\"\"") + "\"";
        }
        return val;
    }
}
