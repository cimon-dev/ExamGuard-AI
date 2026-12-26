package com.examguard.modules.attempts.controller;

import com.examguard.modules.attempts.dto.AttemptDtos.*;
import com.examguard.modules.attempts.service.AttemptCommandService;
import com.examguard.modules.scoring.dto.ScoringDtos.StudentAttemptReceipt;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class AttemptController {

    private final AttemptCommandService attemptService;

    public AttemptController(AttemptCommandService attemptService) {
        this.attemptService = attemptService;
    }

    @PostMapping("/sessions/{sessionId}/attempts/enter")
    public AttemptStateResponse enterSession(
            @PathVariable UUID sessionId,
            @RequestBody(required = false) EnterSessionRequest req,
            HttpServletRequest httpReq
    ) {
        return attemptService.enterSession(sessionId, req, resolveIp(httpReq));
    }

    @PostMapping("/attempts/{attemptId}/verify-ready")
    public AttemptStateResponse markReady(@PathVariable UUID attemptId) {
        return attemptService.markReadyAfterVerification(attemptId);
    }

    @PostMapping("/attempts/{attemptId}/start")
    public AttemptWorkspaceResponse startAttempt(
            @PathVariable UUID attemptId,
            @RequestBody(required = false) EnterSessionRequest req,
            HttpServletRequest httpReq
    ) {
        return attemptService.startAttempt(attemptId, req, resolveIp(httpReq));
    }

    @GetMapping("/attempts/{attemptId}/workspace")
    public AttemptWorkspaceResponse getWorkspace(@PathVariable UUID attemptId) {
        return attemptService.getWorkspace(attemptId);
    }

    @PostMapping("/attempts/{attemptId}/heartbeat")
    public HeartbeatResponse heartbeat(@PathVariable UUID attemptId) {
        return attemptService.heartbeat(attemptId);
    }

    @PutMapping("/attempts/{attemptId}/answers")
    public SaveAnswerResponse saveAnswer(
            @PathVariable UUID attemptId,
            @Valid @RequestBody SaveAnswerRequest req
    ) {
        return attemptService.saveAnswer(attemptId, req);
    }

    @PostMapping("/attempts/{attemptId}/answers/sync")
    public SyncAnswersResponse syncPendingAnswers(
            @PathVariable UUID attemptId,
            @Valid @RequestBody SyncAnswersRequest req
    ) {
        return attemptService.syncPendingAnswers(attemptId, req);
    }

    @PatchMapping("/attempts/{attemptId}/questions/{questionId}/mark")
    public Map<String, Object> markForReview(
            @PathVariable UUID attemptId,
            @PathVariable UUID questionId,
            @RequestBody MarkReviewRequest req
    ) {
        attemptService.markQuestionForReview(attemptId, questionId, req.markedForReview());
        return Map.of("examVersionQuestionId", questionId, "markedForReview", req.markedForReview());
    }

    @PostMapping("/attempts/{attemptId}/interrupt")
    public Map<String, Object> markInterrupted(@PathVariable UUID attemptId) {
        attemptService.markInterrupted(attemptId);
        return Map.of("attemptId", attemptId, "status", "INTERRUPTED");
    }

    @PostMapping("/attempts/{attemptId}/reconnect")
    public AttemptWorkspaceResponse reconnect(
            @PathVariable UUID attemptId,
            @RequestBody(required = false) EnterSessionRequest req,
            HttpServletRequest httpReq
    ) {
        return attemptService.reconnectAttempt(attemptId, req, resolveIp(httpReq));
    }

    @PostMapping("/attempts/{attemptId}/submit")
    public StudentAttemptReceipt submitAttempt(
            @PathVariable UUID attemptId,
            @RequestBody(required = false) SubmitAttemptRequest req
    ) {
        return attemptService.submitAttempt(attemptId);
    }

    private static String resolveIp(HttpServletRequest req) {
        String forwarded = req.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return req.getRemoteAddr();
    }
}

