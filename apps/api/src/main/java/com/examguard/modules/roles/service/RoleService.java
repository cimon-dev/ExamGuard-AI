package com.examguard.modules.roles.service;

import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.modules.audit.service.AuditService;
import com.examguard.modules.roles.dto.RoleDtos.*;
import com.examguard.modules.roles.entity.PermissionEntity;
import com.examguard.modules.roles.entity.RoleEntity;
import com.examguard.modules.roles.repository.PermissionRepository;
import com.examguard.modules.roles.repository.RoleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class RoleService {

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final AuditService auditService;

    public RoleService(
            RoleRepository roleRepository,
            PermissionRepository permissionRepository,
            AuditService auditService
    ) {
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<RoleResponse> listRoles() {
        return roleRepository.findAllByOrderByCodeAsc().stream()
                .map(RoleService::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PermissionResponse> listPermissions() {
        return permissionRepository.findAllByOrderByModuleAscCodeAsc().stream()
                .map(p -> new PermissionResponse(p.getId(), p.getCode(), p.getModule(), p.getDescription()))
                .toList();
    }

    @Transactional
    public RoleResponse updatePermissions(UUID roleId, UpdateRolePermissionsRequest request) {
        RoleEntity role = roleRepository.findWithPermissionsById(roleId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Role not found"));

        Set<String> requested = request.permissionCodes().stream()
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());

        if ("ADMIN".equals(role.getCode()) && (!requested.contains("ROLE_UPDATE") || !requested.contains("USER_READ"))) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Cannot strip core administration permissions from ADMIN");
        }

        List<PermissionEntity> resolved = requested.isEmpty()
                ? List.of()
                : permissionRepository.findByCodeIn(requested);
        if (resolved.size() != requested.size()) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Unknown permission code");
        }

        RoleResponse before = toResponse(role);
        role.setPermissions(new HashSet<>(resolved));
        RoleEntity saved = roleRepository.save(role);
        RoleResponse after = toResponse(saved);

        auditService.record(
                "ROLE_PERMISSIONS_UPDATE",
                "ROLE",
                saved.getId().toString(),
                request.reason().trim(),
                before,
                after
        );
        return after;
    }

    private static RoleResponse toResponse(RoleEntity role) {
        Set<String> perms = role.getPermissions().stream()
                .map(PermissionEntity::getCode)
                .collect(Collectors.toCollection(TreeSet::new));
        return new RoleResponse(role.getId(), role.getCode(), role.getName(), role.getDescription(), role.isSystem(), perms);
    }
}

