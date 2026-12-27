package com.examguard.modules.incidents.controller;

import com.examguard.common.dto.PageResponse;
import com.examguard.modules.incidents.dto.IncidentDtos.*;
import com.examguard.modules.incidents.service.IncidentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/incidents")
public class IncidentController {

    private final IncidentService incidentService;

    public IncidentController(IncidentService incidentService) {
        this.incidentService = incidentService;
    }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('INCIDENT_ASSIGN', 'INCIDENT_RESOLVE', 'PROCTORING_READ')")
    public PageResponse<IncidentSummaryView> search(
            @RequestParam(required = false) UUID sessionId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String severity,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return incidentService.searchIncidents(sessionId, status, severity, page, size);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('INCIDENT_ASSIGN', 'INCIDENT_RESOLVE', 'PROCTORING_READ')")
    public IncidentDetailView getDetail(@PathVariable UUID id) {
        return incidentService.getIncidentDetail(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyAuthority('INCIDENT_ASSIGN', 'INCIDENT_RESOLVE', 'PROCTORING_REVIEW')")
    public IncidentDetailView create(@Valid @RequestBody CreateIncidentRequest req) {
        return incidentService.createIncident(req);
    }

    @PostMapping("/{id}/assign")
    @PreAuthorize("hasAuthority('INCIDENT_ASSIGN')")
    public IncidentDetailView assign(@PathVariable UUID id, @Valid @RequestBody AssignIncidentRequest req) {
        return incidentService.assignIncident(id, req);
    }

    @PostMapping("/{id}/transition")
    @PreAuthorize("hasAuthority('INCIDENT_RESOLVE')")
    public IncidentDetailView transition(@PathVariable UUID id, @Valid @RequestBody TransitionIncidentRequest req) {
        return incidentService.transitionIncident(id, req);
    }

    @PostMapping("/{id}/notes")
    @PreAuthorize("hasAnyAuthority('INCIDENT_ASSIGN', 'INCIDENT_RESOLVE', 'PROCTORING_REVIEW')")
    public IncidentDetailView addNote(@PathVariable UUID id, @Valid @RequestBody AddIncidentNoteRequest req) {
        return incidentService.addNote(id, req);
    }
}

