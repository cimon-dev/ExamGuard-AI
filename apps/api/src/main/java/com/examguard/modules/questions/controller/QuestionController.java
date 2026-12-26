package com.examguard.modules.questions.controller;

import com.examguard.common.dto.PageResponse;
import com.examguard.modules.questions.dto.QuestionDtos.*;
import com.examguard.modules.questions.service.QuestionService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class QuestionController {

    private final QuestionService service;

    public QuestionController(QuestionService service) {
        this.service = service;
    }

    @GetMapping("/question-categories")
    @PreAuthorize("hasAuthority('QUESTION_READ')")
    public List<CategoryResponse> listCategories(@RequestParam(required = false) UUID subjectId) {
        return service.listCategories(subjectId);
    }

    @PostMapping("/question-categories")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('QUESTION_CREATE')")
    public CategoryResponse createCategory(@Valid @RequestBody CategoryRequest req) {
        return service.createCategory(req);
    }

    @GetMapping("/questions")
    @PreAuthorize("hasAuthority('QUESTION_READ')")
    public PageResponse<QuestionResponse> search(
            @RequestParam(required = false) UUID subjectId,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) String difficulty,
            @RequestParam(required = false) String questionType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String tag,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return service.search(subjectId, categoryId, difficulty, questionType, status, q, tag, page, size);
    }

    @GetMapping("/questions/{id}")
    @PreAuthorize("hasAuthority('QUESTION_READ')")
    public QuestionResponse getById(@PathVariable UUID id) {
        return service.getById(id);
    }

    @PostMapping("/questions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('QUESTION_CREATE')")
    public QuestionResponse create(@Valid @RequestBody CreateQuestionRequest req) {
        return service.create(req);
    }

    @PutMapping("/questions/{id}")
    @PreAuthorize("hasAuthority('QUESTION_UPDATE')")
    public QuestionResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateQuestionRequest req) {
        return service.update(id, req);
    }

    @GetMapping("/questions/{id}/versions")
    @PreAuthorize("hasAuthority('QUESTION_READ')")
    public List<QuestionVersionView> listVersions(@PathVariable UUID id) {
        return service.listVersions(id);
    }

    @PostMapping("/questions/{id}/clone")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('QUESTION_CREATE')")
    public QuestionResponse cloneQuestion(@PathVariable UUID id) {
        return service.cloneQuestion(id);
    }

    @PatchMapping("/questions/{id}/archive")
    @PreAuthorize("hasAuthority('QUESTION_UPDATE')")
    public QuestionResponse archive(@PathVariable UUID id, @Valid @RequestBody ArchiveQuestionRequest req) {
        return service.archive(id, req);
    }

    @PostMapping(value = "/questions/{id}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('QUESTION_UPDATE')")
    public AttachmentView uploadAttachment(@PathVariable UUID id, @RequestParam("file") MultipartFile file) {
        return service.uploadAttachment(id, file);
    }

    @GetMapping("/questions/attachments/{attachmentId}/content")
    public ResponseEntity<byte[]> getAttachment(@PathVariable UUID attachmentId) {
        QuestionService.LoadedAttachment loaded = service.downloadAttachment(attachmentId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate())
                .contentType(MediaType.parseMediaType(loaded.mimeType()))
                .body(loaded.bytes());
    }

    @PostMapping(value = "/questions/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('QUESTION_CREATE')")
    public QuestionImportResult importQuestions(
            @RequestParam UUID subjectId,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam("file") MultipartFile file
    ) {
        return service.importQuestions(subjectId, categoryId, file);
    }

    @GetMapping("/questions/export")
    @PreAuthorize("hasAuthority('QUESTION_READ')")
    public ResponseEntity<byte[]> exportCsv(@RequestParam(required = false) UUID subjectId) {
        String csv = service.exportCsv(subjectId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"questions-export.csv\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }
}

