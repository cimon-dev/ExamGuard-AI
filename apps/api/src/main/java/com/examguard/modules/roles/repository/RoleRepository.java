package com.examguard.modules.roles.repository;

import com.examguard.modules.roles.entity.RoleEntity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RoleRepository extends JpaRepository<RoleEntity, UUID> {

    @EntityGraph(attributePaths = "permissions")
    Optional<RoleEntity> findByCode(String code);

    @EntityGraph(attributePaths = "permissions")
    Optional<RoleEntity> findWithPermissionsById(UUID id);

    @EntityGraph(attributePaths = "permissions")
    List<RoleEntity> findAllByOrderByCodeAsc();

    @EntityGraph(attributePaths = "permissions")
    List<RoleEntity> findByCodeIn(Iterable<String> codes);
}

