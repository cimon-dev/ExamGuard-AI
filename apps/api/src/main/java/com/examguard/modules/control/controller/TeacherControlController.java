package com.examguard.modules.control.controller;

import com.examguard.modules.control.dto.ControlDtos.*;
import com.examguard.modules.control.service.TeacherControlService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class TeacherControlController {

    private final TeacherControlService controlService;

    public TeacherControlController(TeacherControlService controlService) {
        this.controlService = controlService;
    }

    @GetMapping("/sessions/{sessionId}/control")
    @PreAuthorize("hasAnyAuthority('ATTEMPT_READ', 'PROCTORING_READ')")
    public SessionControlDashboardResponse getControlDashboard(
            @PathVariable UUID sessionId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size
    ) {
        return controlService.getSessionControlDashboard(sessionId, status, q, page, size);
    }

    @GetMapping("/attempts/{attemptId}/control-detail")
    @PreAuthorize("hasAnyAuthority('ATTEMPT_READ', 'PROCTORING_READ')")
    public AttemptControlDetailResponse getAttemptControlDetail(@PathVariable UUID attemptId) {
        return controlService.getAttemptControlDetail(attemptId);
    }

    @PostMapping("/attempts/{attemptId}/extend-time")
    @PreAuthorize("hasAnyAuthority('ATTEMPT_EXTEND_TIME', 'PROCTORING_REVIEW')")
    public ExtensionView extendAttemptTime(
            @PathVariable UUID attemptId,
            @Valid @RequestBody ExtendTimeRequest req
    ) {
        return controlService.extendAttemptTime(attemptId, req);
    }

    @PostMapping("/sessions/{sessionId}/extend-time")
    @PreAuthorize("hasAuthority('ATTEMPT_EXTEND_TIME')")
    public BulkExtendResult extendSessionTime(
            @PathVariable UUID sessionId,
            @Valid @RequestBody ExtendSessionTimeRequest req
    ) {
        return controlService.extendSessionTime(sessionId, req);
    }

    @PostMapping("/attempts/{attemptId}/pause")
    @PreAuthorize("hasAnyAuthority('ATTEMPT_PAUSE', 'PROCTORING_REVIEW')")
    public Map<String, Object> pauseAttempt(
            @PathVariable UUID attemptId,
            @Valid @RequestBody ReasonRequest req
    ) {
        controlService.pauseAttempt(attemptId, req);
        return Map.of("attemptId", attemptId, "status", "PAUSED");
    }

    @PostMapping("/attempts/{attemptId}/resume")
    @PreAuthorize("hasAnyAuthority('ATTEMPT_RESUME', 'PROCTORING_REVIEW')")
    public Map<String, Object> resumeAttempt(
            @PathVariable UUID attemptId,
            @Valid @RequestBody ReasonRequest req
    ) {
        controlService.resumeAttempt(attemptId, req);
        return Map.of("attemptId", attemptId, "status", "IN_PROGRESS");
    }

    @PostMapping("/attempts/{attemptId}/force-submit")
    @PreAuthorize("hasAnyAuthority('ATTEMPT_VOID', 'SESSION_CLOSE', 'ATTEMPT_PAUSE')")
    public Map<String, Object> forceSubmitAttempt(
            @PathVariable UUID attemptId,
            @Valid @RequestBody ReasonRequest req
    ) {
        controlService.forceSubmitAttempt(attemptId, req);
        return Map.of("attemptId", attemptId, "status", "AUTO_SUBMITTED");
    }

    @PostMapping("/attempts/{attemptId}/restore-snapshot")
    @PreAuthorize("hasAnyAuthority('ATTEMPT_RESET', 'INCIDENT_RESOLVE')")
    public Map<String, Object> restoreSnapshot(
            @PathVariable UUID attemptId,
            @Valid @RequestBody RestoreSnapshotRequest req
    ) {
        controlService.restoreSnapshot(attemptId, req);
        return Map.of("attemptId", attemptId, "restored", true);
    }

    @PostMapping("/attempts/{attemptId}/reset")
    @PreAuthorize("hasAuthority('ATTEMPT_RESET')")
    public ResetAttemptResult resetAttempt(
            @PathVariable UUID attemptId,
            @Valid @RequestBody ResetAttemptRequest req
    ) {
        return controlService.resetAttempt(attemptId, req);
    }

    @PostMapping("/attempts/{attemptId}/void")
    @PreAuthorize("hasAuthority('ATTEMPT_VOID')")
    public Map<String, Object> voidAttempt(
            @PathVariable UUID attemptId,
            @Valid @RequestBody ReasonRequest req
    ) {
        controlService.voidAttempt(attemptId, req);
        return Map.of("attemptId", attemptId, "status", "VOIDED");
    }

    @PostMapping("/attempts/{attemptId}/reopen")
    @PreAuthorize("hasAuthority('ATTEMPT_REOPEN')")
    public Map<String, Object> reopenAttempt(
            @PathVariable UUID attemptId,
            @Valid @RequestBody ReopenAttemptRequest req
    ) {
        controlService.reopenAttempt(attemptId, req);
        return Map.of("attemptId", attemptId, "status", "IN_PROGRESS");
    }

    @PostMapping("/sessions/{sessionId}/students/{studentId}/retake")
    @PreAuthorize("hasAuthority('ATTEMPT_RESET')")
    public Map<String, Object> grantRetake(
            @PathVariable UUID sessionId,
            @PathVariable UUID studentId,
            @Valid @RequestBody ReasonRequest req
    ) {
        controlService.grantRetake(sessionId, studentId, req);
        return Map.of("sessionId", sessionId, "studentId", studentId, "accessStatus", "RETAKE_GRANTED");
    }

    @PostMapping("/attempts/{attemptId}/reshuffle")
    @PreAuthorize("hasAuthority('EXAM_RESHUFFLE')")
    public Map<String, Object> reshuffleAttempt(
            @PathVariable UUID attemptId,
            @Valid @RequestBody ReasonRequest req
    ) {
        controlService.reshuffleAttempt(attemptId, req);
        return Map.of("attemptId", attemptId, "reshuffled", true);
    }

    @PostMapping("/attempts/{attemptId}/reissue-exam")
    @PreAuthorize("hasAuthority('EXAM_REISSUE')")
    public ResetAttemptResult reissueExam(
            @PathVariable UUID attemptId,
            @Valid @RequestBody ReissueExamRequest req
    ) {
        return controlService.reissueExam(attemptId, req);
    }

    @PostMapping("/attempts/{attemptId}/request-reverification")
    @PreAuthorize("hasAnyAuthority('PROCTORING_REVIEW', 'ATTEMPT_PAUSE')")
    public Map<String, Object> requestReverification(
            @PathVariable UUID attemptId,
            @Valid @RequestBody ReasonRequest req
    ) {
        controlService.requestReverification(attemptId, req);
        return Map.of("attemptId", attemptId, "reverificationRequested", true);
    }

    @PostMapping("/attempts/{attemptId}/confirm-identity")
    @PreAuthorize("hasAnyAuthority('PROCTORING_REVIEW', 'ATTEMPT_PAUSE')")
    public Map<String, Object> confirmIdentity(
            @PathVariable UUID attemptId,
            @Valid @RequestBody ReasonRequest req
    ) {
        controlService.confirmIdentity(attemptId, req);
        return Map.of("attemptId", attemptId, "identityConfirmed", true);
    }

    @PostMapping("/attempts/{attemptId}/message")
    @PreAuthorize("hasAnyAuthority('PROCTORING_REVIEW', 'ATTEMPT_READ')")
    public Map<String, Object> sendMessage(
            @PathVariable UUID attemptId,
            @Valid @RequestBody SendMessageRequest req
    ) {
        controlService.sendStudentMessage(attemptId, req);
        return Map.of("attemptId", attemptId, "sent", true);
    }

    @PostMapping("/sessions/{sessionId}/students/{studentId}/access")
    @PreAuthorize("hasAnyAuthority('ATTEMPT_VOID', 'SESSION_START')")
    public Map<String, Object> setStudentAccess(
            @PathVariable UUID sessionId,
            @PathVariable UUID studentId,
            @Valid @RequestBody StudentAccessRequest req
    ) {
        controlService.setStudentAccess(sessionId, studentId, req);
        return Map.of("sessionId", sessionId, "studentId", studentId, "action", req.action().toUpperCase());
    }
}

