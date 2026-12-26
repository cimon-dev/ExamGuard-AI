package com.examguard.modules.exams.controller;

import com.examguard.common.dto.PageResponse;
import com.examguard.modules.exams.dto.ExamDtos.*;
import com.examguard.modules.exams.service.ExamService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class ExamController {

    private final ExamService examService;

    public ExamController(ExamService examService) {
        this.examService = examService;
    }

    // --- Policies ---
    @GetMapping("/exam-policies")
    @PreAuthorize("hasAnyAuthority('EXAM_CREATE', 'EXAM_PUBLISH', 'SESSION_CREATE')")
    public List<PolicyResponse> listPolicies() {
        return examService.listPolicies();
    }

    @PostMapping("/exam-policies")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('EXAM_CREATE')")
    public PolicyResponse createPolicy(@Valid @RequestBody PolicyRequest req) {
        return examService.createPolicy(req);
    }

    @PutMapping("/exam-policies/{id}")
    @PreAuthorize("hasAuthority('EXAM_CREATE')")
    public PolicyResponse updatePolicy(@PathVariable UUID id, @Valid @RequestBody PolicyRequest req) {
        return examService.updatePolicy(id, req);
    }

    // --- Templates / Blueprints ---
    @GetMapping("/exam-templates")
    @PreAuthorize("hasAuthority('EXAM_CREATE')")
    public List<TemplateResponse> listTemplates(@RequestParam(required = false) UUID subjectId) {
        return examService.listTemplates(subjectId);
    }

    @PostMapping("/exam-templates")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('EXAM_CREATE')")
    public TemplateResponse createTemplate(@Valid @RequestBody TemplateRequest req) {
        return examService.createTemplate(req);
    }

    // --- Exams ---
    @GetMapping("/exams")
    @PreAuthorize("hasAnyAuthority('EXAM_CREATE', 'EXAM_PUBLISH', 'SESSION_CREATE')")
    public PageResponse<ExamSummaryResponse> searchExams(
            @RequestParam(required = false) UUID subjectId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return examService.searchExams(subjectId, status, q, page, size);
    }

    @GetMapping("/exams/{id}")
    @PreAuthorize("hasAnyAuthority('EXAM_CREATE', 'EXAM_PUBLISH', 'EXAM_VERSION')")
    public ExamDetailResponse getExam(
            @PathVariable UUID id,
            @RequestParam(required = false) Integer versionNo,
            @RequestParam(required = false) String variantCode
    ) {
        return examService.getExamDetail(id, versionNo, variantCode);
    }

    @PostMapping("/exams")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('EXAM_CREATE')")
    public ExamDetailResponse createExam(@Valid @RequestBody CreateExamRequest req) {
        return examService.createExam(req);
    }

    @PutMapping("/exams/{id}")
    @PreAuthorize("hasAuthority('EXAM_CREATE')")
    public ExamDetailResponse updateExam(@PathVariable UUID id, @Valid @RequestBody UpdateExamRequest req) {
        return examService.updateExam(id, req);
    }

    @PostMapping("/exams/{id}/publish")
    @PreAuthorize("hasAuthority('EXAM_PUBLISH')")
    public ExamDetailResponse publishExam(@PathVariable UUID id, @RequestBody(required = false) PublishExamRequest req) {
        return examService.publishExam(id, req);
    }

    @PostMapping("/exams/{id}/versions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('EXAM_VERSION')")
    public ExamDetailResponse createNewVersion(@PathVariable UUID id, @RequestBody(required = false) CreateNewVersionRequest req) {
        return examService.createNewVersion(id, req);
    }

    @GetMapping("/exams/{id}/versions/compare")
    @PreAuthorize("hasAuthority('EXAM_VERSION')")
    public VersionCompareResponse compareVersions(
            @PathVariable UUID id,
            @RequestParam int fromVersion,
            @RequestParam int toVersion
    ) {
        return examService.compareVersions(id, fromVersion, toVersion);
    }

    @GetMapping("/exams/{id}/preview/student")
    @PreAuthorize("hasAnyAuthority('EXAM_CREATE', 'EXAM_PUBLISH', 'EXAM_VERSION')")
    public StudentExamPreviewResponse studentPreview(
            @PathVariable UUID id,
            @RequestParam(required = false) Integer versionNo,
            @RequestParam(required = false) String variantCode
    ) {
        return examService.studentPreview(id, versionNo, variantCode);
    }

    @PostMapping("/exams/{id}/clone")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('EXAM_CREATE')")
    public ExamDetailResponse cloneExam(@PathVariable UUID id, @RequestBody(required = false) CloneExamRequest req) {
        return examService.cloneExam(id, req);
    }

    @PatchMapping("/exams/{id}/archive")
    @PreAuthorize("hasAuthority('EXAM_CREATE')")
    public ExamSummaryResponse archiveExam(@PathVariable UUID id, @Valid @RequestBody ArchiveExamRequest req) {
        return examService.archiveExam(id, req);
    }
}
