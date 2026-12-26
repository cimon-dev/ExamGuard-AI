package com.examguard.modules.roles.repository;

import com.examguard.modules.roles.entity.UserPermissionOverrideEntity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface UserPermissionOverrideRepository extends JpaRepository<UserPermissionOverrideEntity, UUID> {

    @EntityGraph(attributePaths = "permission")
    List<UserPermissionOverrideEntity> findByUserIdOrderByCreatedAtDesc(UUID userId);
}

