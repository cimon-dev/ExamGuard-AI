package com.examguard.modules.organization.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class OrganizationDtos {

    private OrganizationDtos() {}

    public record OrganizationRequest(@NotBlank @Size(max = 32) String code, @NotBlank @Size(max = 160) String name) {}
    public record OrganizationResponse(UUID id, String code, String name, String status, Instant createdAt) {}

    public record DepartmentRequest(
            @NotNull UUID organizationId,
            @NotBlank @Size(max = 32) String code,
            @NotBlank @Size(max = 160) String name
    ) {}
    public record DepartmentResponse(UUID id, UUID organizationId, String code, String name, String status, Instant createdAt) {}

    public record AcademicTermRequest(
            @NotNull UUID organizationId,
            @NotBlank @Size(max = 32) String code,
            @NotBlank @Size(max = 160) String name,
            @NotNull LocalDate startDate,
            @NotNull LocalDate endDate
    ) {}
    public record AcademicTermResponse(UUID id, UUID organizationId, String code, String name, LocalDate startDate, LocalDate endDate, String status) {}

    public record SubjectRequest(
            @NotNull UUID departmentId,
            @NotBlank @Size(max = 32) String code,
            @NotBlank @Size(max = 160) String name,
            @Min(1) int credits
    ) {}
    public record SubjectResponse(UUID id, UUID departmentId, String code, String name, int credits, String status) {}

    public record ClassRequest(
            @NotNull UUID departmentId,
            @NotNull UUID subjectId,
            @NotNull UUID academicTermId,
            @NotBlank @Size(max = 48) String code,
            @NotBlank @Size(max = 160) String name
    ) {}
    public record ClassResponse(
            UUID id,
            UUID departmentId,
            UUID subjectId,
            UUID academicTermId,
            String code,
            String name,
            String status,
            Instant createdAt
    ) {}

    public record ArchiveRequest(@NotBlank @Size(min = 5, max = 500) String reason) {}

    public record AssignTeacherRequest(@NotNull UUID teacherId, String roleInClass) {}
    public record TeacherAssignmentResponse(UUID id, UUID classId, UUID teacherId, String username, String fullName, String roleInClass, Instant assignedAt) {}

    public record EnrollStudentsRequest(@NotNull List<UUID> studentIds) {}
    public record ClassStudentResponse(UUID studentId, String username, String fullName, String studentCode, String email, Instant enrolledAt) {}
    public record RosterImportResult(int totalRows, int enrolledCount, int skippedCount, List<String> missingUsernames) {}
}

