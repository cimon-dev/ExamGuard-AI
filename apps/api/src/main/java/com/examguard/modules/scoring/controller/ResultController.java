package com.examguard.modules.scoring.controller;

import com.examguard.modules.scoring.dto.ScoringDtos.*;
import com.examguard.modules.scoring.service.ScoringService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class ResultController {

    private final ScoringService scoringService;

    public ResultController(ScoringService scoringService) {
        this.scoringService = scoringService;
    }

    @GetMapping("/sessions/{sessionId}/results")
    @PreAuthorize("hasAuthority('RESULT_READ')")
    public SessionResultsResponse getSessionResults(@PathVariable UUID sessionId) {
        return scoringService.getSessionResults(sessionId);
    }

    @PostMapping("/sessions/{sessionId}/results/publish")
    @PreAuthorize("hasAuthority('RESULT_PUBLISH')")
    public Map<String, Object> publishSessionResults(
            @PathVariable UUID sessionId,
            @RequestBody(required = false) PublishResultsRequest req
    ) {
        int publishedCount = scoringService.publishSessionResults(sessionId, req);
        return Map.of("sessionId", sessionId, "newlyPublished", publishedCount);
    }

    @PostMapping("/sessions/{sessionId}/results/recalculate")
    @PreAuthorize("hasAuthority('RESULT_PUBLISH')")
    public RecalculateResponse recalculate(
            @PathVariable UUID sessionId,
            @Valid @RequestBody RecalculateRequest req
    ) {
        return scoringService.recalculateForFaultyQuestion(sessionId, req);
    }

    @GetMapping("/results/{resultId}/revisions")
    @PreAuthorize("hasAuthority('RESULT_READ')")
    public List<ResultRevisionView> listRevisions(@PathVariable UUID resultId) {
        return scoringService.listRevisions(resultId);
    }

    @GetMapping("/attempts/{attemptId}/receipt")
    public StudentAttemptReceipt getAttemptReceipt(@PathVariable UUID attemptId) {
        return scoringService.getAttemptReceipt(attemptId);
    }
}

