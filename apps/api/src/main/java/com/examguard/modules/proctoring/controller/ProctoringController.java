package com.examguard.modules.proctoring.controller;

import com.examguard.modules.proctoring.dto.ProctoringDtos.*;
import com.examguard.modules.proctoring.service.EvidenceService;
import com.examguard.modules.proctoring.service.ProctoringService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class ProctoringController {

    private final ProctoringService proctoringService;
    private final EvidenceService evidenceService;

    public ProctoringController(ProctoringService proctoringService, EvidenceService evidenceService) {
        this.proctoringService = proctoringService;
        this.evidenceService = evidenceService;
    }

    @PostMapping("/proctoring/attempts/{attemptId}/events/batch")
    public BrowserEventsBatchResponse submitEventsBatch(
            @PathVariable UUID attemptId,
            @Valid @RequestBody BrowserEventsBatchRequest req
    ) {
        return proctoringService.recordBrowserEventsBatch(attemptId, req);
    }

    @PostMapping("/proctoring/attempts/{attemptId}/ai-frame")
    public AiFrameResponse submitAiFrame(
            @PathVariable UUID attemptId,
            @Valid @RequestBody AiFrameRequest req
    ) {
        return proctoringService.analyzeContinuousAiFrame(attemptId, req);
    }

    @GetMapping("/proctoring/sessions")
    @PreAuthorize("hasAnyAuthority('PROCTORING_READ', 'ATTEMPT_READ')")
    public List<ProctorSessionItem> listMonitorableSessions() {
        return proctoringService.listMonitorableSessions();
    }

    @GetMapping("/proctoring/sessions/{sessionId}/monitor")
    @PreAuthorize("hasAnyAuthority('PROCTORING_READ', 'ATTEMPT_READ')")
    public SessionMonitorResponse getSessionMonitor(@PathVariable UUID sessionId) {
        return proctoringService.getSessionMonitor(sessionId);
    }

    @GetMapping("/proctoring/attempts/{attemptId}/timeline")
    @PreAuthorize("hasAnyAuthority('PROCTORING_READ', 'ATTEMPT_READ')")
    public AttemptProctoringTimelineResponse getAttemptTimeline(@PathVariable UUID attemptId) {
        return proctoringService.getAttemptTimeline(attemptId);
    }

    @PostMapping("/proctoring/alerts/{alertId}/review")
    @PreAuthorize("hasAuthority('PROCTORING_REVIEW')")
    public AlertView reviewAlert(
            @PathVariable UUID alertId,
            @Valid @RequestBody ReviewAlertRequest req
    ) {
        return proctoringService.reviewAlert(alertId, req);
    }

    @GetMapping("/evidence/{evidenceId}/access-url")
    @PreAuthorize("hasAnyAuthority('PROCTORING_READ', 'PROCTORING_REVIEW')")
    public EvidenceAccessUrlResponse getEvidenceAccessUrl(@PathVariable UUID evidenceId) {
        return evidenceService.generateSignedAccessUrl(evidenceId);
    }

    @GetMapping("/evidence/{evidenceId}/content")
    public ResponseEntity<byte[]> streamSignedEvidence(
            @PathVariable UUID evidenceId,
            @RequestParam("exp") long exp,
            @RequestParam("uid") UUID uid,
            @RequestParam("sig") String sig
    ) {
        EvidenceService.EvidencePayload payload = evidenceService.streamSignedContent(evidenceId, exp, uid, sig);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .contentType(MediaType.parseMediaType(payload.mimeType()))
                .body(payload.bytes());
    }
}
