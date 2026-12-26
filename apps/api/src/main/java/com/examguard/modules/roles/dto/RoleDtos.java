package com.examguard.modules.roles.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;
import java.util.UUID;

public final class RoleDtos {

    private RoleDtos() {}

    public record PermissionResponse(UUID id, String code, String module, String description) {}

    public record RoleResponse(
            UUID id,
            String code,
            String name,
            String description,
            boolean system,
            Set<String> permissionCodes
    ) {}

    public record UpdateRolePermissionsRequest(
            @NotNull Set<String> permissionCodes,
            @NotBlank @Size(min = 5, max = 500) String reason
    ) {}
}

