package com.examguard.modules.incidents.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class IncidentDtos {
    private IncidentDtos() {}

    public record CreateIncidentRequest(
            @NotNull UUID sessionId,
            UUID attemptId,
            UUID studentId,
            @NotBlank @Size(max = 64) String incidentType,
            @NotBlank String severity, // LOW | MEDIUM | HIGH | CRITICAL
            @NotBlank @Size(min = 5, max = 240) String summary,
            @Size(max = 2000) String description
    ) {}

    public record AssignIncidentRequest(
            @NotNull UUID assigneeId,
            @Size(max = 500) String note
    ) {}

    public record TransitionIncidentRequest(
            @NotBlank String targetStatus,
            @NotBlank @Size(min = 5, max = 500) String note
    ) {}

    public record AddIncidentNoteRequest(
            @NotBlank @Size(min = 3, max = 1000) String note,
            UUID evidenceAssetId
    ) {}

    public record IncidentSummaryView(
            UUID id,
            UUID sessionId,
            String sessionCode,
            UUID attemptId,
            UUID studentId,
            String studentName,
            String incidentType,
            String severity,
            String status,
            String summary,
            UUID currentAssigneeId,
            String currentAssigneeName,
            Instant openedAt,
            Instant resolvedAt,
            Instant closedAt,
            Instant updatedAt
    ) {}

    public record IncidentEventView(
            UUID id,
            String eventType,
            String note,
            UUID evidenceAssetId,
            UUID actorId,
            String actorName,
            Instant createdAt
    ) {}

    public record IncidentAssignmentView(
            UUID id,
            UUID assigneeId,
            String assigneeName,
            UUID assignedBy,
            Instant assignedAt,
            Instant unassignedAt
    ) {}

    public record RecoveryActionView(
            UUID id,
            UUID incidentId,
            UUID attemptId,
            String recoveryType,
            String outcome,
            Map<String, Object> details,
            UUID actorId,
            String actorName,
            Instant createdAt
    ) {}

    public record IncidentDetailView(
            IncidentSummaryView summary,
            String description,
            String resolutionSummary,
            List<IncidentEventView> events,
            List<IncidentAssignmentView> assignments,
            List<RecoveryActionView> recoveryActions
    ) {}
}

