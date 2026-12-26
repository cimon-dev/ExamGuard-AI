package com.examguard.modules.roles.repository;

import com.examguard.modules.roles.entity.PermissionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PermissionRepository extends JpaRepository<PermissionEntity, UUID> {
    Optional<PermissionEntity> findByCode(String code);
    List<PermissionEntity> findAllByOrderByModuleAscCodeAsc();
    List<PermissionEntity> findByCodeIn(Iterable<String> codes);
}

