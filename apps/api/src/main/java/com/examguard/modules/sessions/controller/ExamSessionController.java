package com.examguard.modules.sessions.controller;

import com.examguard.common.dto.PageResponse;
import com.examguard.modules.sessions.dto.SessionDtos.*;
import com.examguard.modules.sessions.service.ExamSessionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class ExamSessionController {

    private final ExamSessionService sessionService;

    public ExamSessionController(ExamSessionService sessionService) {
        this.sessionService = sessionService;
    }

    @GetMapping("/sessions")
    @PreAuthorize("hasAnyAuthority('SESSION_CREATE', 'SESSION_START', 'ATTEMPT_READ', 'PROCTORING_READ')")
    public PageResponse<SessionSummaryResponse> searchSessions(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return sessionService.searchSessions(status, q, page, size);
    }

    @GetMapping("/sessions/{id}")
    @PreAuthorize("hasAnyAuthority('SESSION_CREATE', 'SESSION_START', 'ATTEMPT_READ', 'PROCTORING_READ')")
    public SessionDetailResponse getDetail(@PathVariable UUID id) {
        return sessionService.getSessionDetail(id);
    }

    @PostMapping("/sessions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SESSION_CREATE')")
    public SessionDetailResponse create(@Valid @RequestBody CreateSessionRequest req) {
        return sessionService.createSession(req);
    }

    @PostMapping("/sessions/{id}/students")
    @PreAuthorize("hasAuthority('SESSION_CREATE')")
    public SessionDetailResponse assignStudents(@PathVariable UUID id, @RequestBody AssignStudentsRequest req) {
        return sessionService.assignStudents(id, req);
    }

    @DeleteMapping("/sessions/{id}/students/{studentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('SESSION_CREATE')")
    public void removeStudent(@PathVariable UUID id, @PathVariable UUID studentId) {
        sessionService.removeStudent(id, studentId);
    }

    @PostMapping("/sessions/{id}/proctors")
    @PreAuthorize("hasAuthority('SESSION_CREATE')")
    public SessionDetailResponse assignProctor(@PathVariable UUID id, @Valid @RequestBody AssignProctorRequest req) {
        return sessionService.assignProctor(id, req);
    }

    @PutMapping("/sessions/{id}/policy")
    @PreAuthorize("hasAuthority('SESSION_START')")
    public SessionDetailResponse updatePolicy(@PathVariable UUID id, @Valid @RequestBody UpdateSessionPolicyRequest req) {
        return sessionService.updatePolicy(id, req);
    }

    @PostMapping("/sessions/{id}/transition")
    @PreAuthorize("hasAnyAuthority('SESSION_START', 'SESSION_CLOSE')")
    public SessionSummaryResponse transitionStatus(@PathVariable UUID id, @Valid @RequestBody TransitionSessionRequest req) {
        return sessionService.transitionStatus(id, req);
    }

    @GetMapping("/student/sessions")
    public List<StudentSessionItem> listMyStudentSessions() {
        return sessionService.listMyStudentSessions();
    }
}

