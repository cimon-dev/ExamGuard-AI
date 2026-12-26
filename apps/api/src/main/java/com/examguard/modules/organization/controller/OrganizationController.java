package com.examguard.modules.organization.controller;

import com.examguard.modules.organization.dto.OrganizationDtos.*;
import com.examguard.modules.organization.service.OrganizationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class OrganizationController {

    private final OrganizationService service;

    public OrganizationController(OrganizationService service) {
        this.service = service;
    }

    @GetMapping("/organizations")
    @PreAuthorize("hasAuthority('ORG_READ')")
    public List<OrganizationResponse> listOrganizations() {
        return service.listOrganizations();
    }

    @PostMapping("/organizations")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ORG_MANAGE')")
    public OrganizationResponse createOrganization(@Valid @RequestBody OrganizationRequest req) {
        return service.createOrganization(req);
    }

    @GetMapping("/departments")
    @PreAuthorize("hasAuthority('ORG_READ')")
    public List<DepartmentResponse> listDepartments() {
        return service.listDepartments();
    }

    @PostMapping("/departments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ORG_MANAGE')")
    public DepartmentResponse createDepartment(@Valid @RequestBody DepartmentRequest req) {
        return service.createDepartment(req);
    }

    @PatchMapping("/departments/{id}/archive")
    @PreAuthorize("hasAuthority('ORG_MANAGE')")
    public DepartmentResponse archiveDepartment(@PathVariable UUID id, @Valid @RequestBody ArchiveRequest req) {
        return service.archiveDepartment(id, req);
    }

    @GetMapping("/academic-terms")
    @PreAuthorize("hasAuthority('ORG_READ')")
    public List<AcademicTermResponse> listTerms() {
        return service.listTerms();
    }

    @PostMapping("/academic-terms")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ORG_MANAGE')")
    public AcademicTermResponse createTerm(@Valid @RequestBody AcademicTermRequest req) {
        return service.createTerm(req);
    }

    @GetMapping("/subjects")
    @PreAuthorize("hasAuthority('ORG_READ')")
    public List<SubjectResponse> listSubjects() {
        return service.listSubjects();
    }

    @PostMapping("/subjects")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ORG_MANAGE')")
    public SubjectResponse createSubject(@Valid @RequestBody SubjectRequest req) {
        return service.createSubject(req);
    }

    @PatchMapping("/subjects/{id}/archive")
    @PreAuthorize("hasAuthority('ORG_MANAGE')")
    public SubjectResponse archiveSubject(@PathVariable UUID id, @Valid @RequestBody ArchiveRequest req) {
        return service.archiveSubject(id, req);
    }

    @GetMapping("/classes")
    @PreAuthorize("hasAuthority('ORG_READ')")
    public List<ClassResponse> listClasses() {
        return service.listClasses();
    }

    @PostMapping("/classes")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ORG_MANAGE')")
    public ClassResponse createClass(@Valid @RequestBody ClassRequest req) {
        return service.createClass(req);
    }

    @PatchMapping("/classes/{id}/archive")
    @PreAuthorize("hasAuthority('ORG_MANAGE')")
    public ClassResponse archiveClass(@PathVariable UUID id, @Valid @RequestBody ArchiveRequest req) {
        return service.archiveClass(id, req);
    }

    @GetMapping("/classes/{id}/teachers")
    @PreAuthorize("hasAuthority('ORG_READ')")
    public List<TeacherAssignmentResponse> listClassTeachers(@PathVariable UUID id) {
        return service.listClassTeachers(id);
    }

    @PostMapping("/classes/{id}/teachers")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ORG_MANAGE')")
    public TeacherAssignmentResponse assignTeacher(@PathVariable UUID id, @Valid @RequestBody AssignTeacherRequest req) {
        return service.assignTeacher(id, req);
    }

    @DeleteMapping("/classes/{id}/teachers/{teacherId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('ORG_MANAGE')")
    public void unassignTeacher(@PathVariable UUID id, @PathVariable UUID teacherId) {
        service.unassignTeacher(id, teacherId);
    }

    @GetMapping("/classes/{id}/students")
    @PreAuthorize("hasAuthority('ORG_READ')")
    public List<ClassStudentResponse> listClassStudents(@PathVariable UUID id) {
        return service.listClassStudents(id);
    }

    @PostMapping("/classes/{id}/students")
    @PreAuthorize("hasAuthority('ORG_MANAGE')")
    public Map<String, Integer> enrollStudents(@PathVariable UUID id, @Valid @RequestBody EnrollStudentsRequest req) {
        return Map.of("enrolledCount", service.enrollStudents(id, req));
    }

    @DeleteMapping("/classes/{id}/students/{studentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('ORG_MANAGE')")
    public void removeStudent(@PathVariable UUID id, @PathVariable UUID studentId) {
        service.removeStudent(id, studentId);
    }

    @PostMapping(value = "/classes/{id}/students/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('ORG_MANAGE')")
    public RosterImportResult importStudentsCsv(@PathVariable UUID id, @RequestParam("file") MultipartFile file) {
        return service.importStudentsCsv(id, file);
    }

    @GetMapping("/classes/{id}/students/export")
    @PreAuthorize("hasAuthority('ORG_READ')")
    public ResponseEntity<byte[]> exportStudentsCsv(@PathVariable UUID id) {
        String csv = service.exportStudentsCsv(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"class-" + id + "-students.csv\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }
}

