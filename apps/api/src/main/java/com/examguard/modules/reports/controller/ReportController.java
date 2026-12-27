package com.examguard.modules.reports.controller;

import com.examguard.modules.reports.dto.ReportDtos.*;
import com.examguard.modules.reports.service.ReportAnalyticsService;
import com.examguard.modules.reports.service.ReportAnalyticsService.DownloadPayload;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/reports")
public class ReportController {

    private final ReportAnalyticsService reportService;

    public ReportController(ReportAnalyticsService reportService) {
        this.reportService = reportService;
    }

    @GetMapping("/sessions/{sessionId}/exam")
    @PreAuthorize("hasAuthority('RESULT_READ')")
    public ExamAnalyticsReport getExamReport(@PathVariable UUID sessionId) {
        return reportService.getExamAnalytics(sessionId);
    }

    @GetMapping("/sessions/{sessionId}/proctoring")
    @PreAuthorize("hasAnyAuthority('PROCTORING_READ', 'RESULT_READ')")
    public ProctoringAnalyticsReport getProctoringReport(@PathVariable UUID sessionId) {
        return reportService.getProctoringAnalytics(sessionId);
    }

    @GetMapping("/sessions/{sessionId}/recovery")
    @PreAuthorize("hasAnyAuthority('INCIDENT_ASSIGN', 'INCIDENT_RESOLVE', 'RESULT_READ')")
    public RecoveryAnalyticsReport getRecoveryReport(@PathVariable UUID sessionId) {
        return reportService.getRecoveryAnalytics(sessionId);
    }

    @GetMapping("/exports")
    @PreAuthorize("hasAnyAuthority('RESULT_EXPORT', 'AUDIT_READ')")
    public List<ReportExportView> listExports() {
        return reportService.listExports();
    }

    @PostMapping("/exports")
    @PreAuthorize("hasAnyAuthority('RESULT_EXPORT', 'AUDIT_READ')")
    public ReportExportView createExport(@Valid @RequestBody ExportReportRequest req) {
        return reportService.createExport(req);
    }

    @GetMapping("/exports/{id}/download")
    @PreAuthorize("hasAnyAuthority('RESULT_EXPORT', 'AUDIT_READ')")
    public ResponseEntity<byte[]> downloadExport(@PathVariable UUID id) {
        DownloadPayload payload = reportService.downloadExport(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + payload.filename() + "\"")
                .contentType(MediaType.parseMediaType(payload.mimeType()))
                .body(payload.bytes());
    }
}

