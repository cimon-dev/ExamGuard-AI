package com.examguard.security;

import java.security.Principal;
import java.util.Set;
import java.util.UUID;

public record ExamGuardPrincipal(
        UUID userId,
        String username,
        Set<String> roles,
        Set<String> permissions,
        UUID tokenFamilyId,
        boolean mustChangePassword
) implements Principal {
    @Override
    public String getName() {
        return userId.toString();
    }
    public boolean hasRole(String roleCode) {
        return roles.contains(roleCode);
    }

    public boolean hasPermission(String permissionCode) {
        return permissions.contains(permissionCode);
    }

    public String primaryRole() {
        if (roles.contains("ADMIN")) return "ADMIN";
        if (roles.contains("TEACHER")) return "TEACHER";
        if (roles.contains("PROCTOR")) return "PROCTOR";
        if (roles.contains("STUDENT")) return "STUDENT";
        return roles.stream().findFirst().orElse("UNKNOWN");
    }
}

