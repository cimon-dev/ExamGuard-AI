package com.examguard.modules.users.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class UserDtos {

    private UserDtos() {}

    public record UserResponse(
            UUID id,
            String username,
            String email,
            String fullName,
            String studentOrStaffCode,
            String phone,
            String status,
            boolean mustChangePassword,
            Set<String> roles,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record CreateUserRequest(
            @NotBlank @Size(min = 3, max = 64) String username,
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Size(min = 8, max = 128) String password,
            @NotBlank @Size(max = 160) String fullName,
            @Size(max = 64) String studentOrStaffCode,
            @Size(max = 32) String phone,
            @NotEmpty Set<String> roleCodes
    ) {}

    public record UpdateUserRequest(
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Size(max = 160) String fullName,
            @Size(max = 64) String studentOrStaffCode,
            @Size(max = 32) String phone
    ) {}

    public record ChangeUserStatusRequest(
            @NotBlank String status, // ACTIVE or DISABLED
            @NotBlank @Size(min = 5, max = 500) String reason
    ) {}

    public record UpdateUserRolesRequest(
            @NotEmpty Set<String> roleCodes,
            @NotBlank @Size(min = 5, max = 500) String reason
    ) {}

    public record CreatePermissionOverrideRequest(
            @NotBlank String permissionCode,
            @NotBlank String effect, // GRANT or DENY
            String scopeType,
            UUID scopeId,
            Instant expiresAt,
            @NotBlank @Size(min = 5, max = 500) String reason
    ) {}

    public record PermissionOverrideResponse(
            UUID id,
            String permissionCode,
            String effect,
            String scopeType,
            UUID scopeId,
            String reason,
            Instant expiresAt,
            Instant createdAt
    ) {}

    public record UserImportRowError(int rowNumber, String field, String code) {}

    public record UserImportResult(
            int totalRows,
            int importedCount,
            int skippedCount,
            List<UserImportRowError> errors
    ) {}
}

