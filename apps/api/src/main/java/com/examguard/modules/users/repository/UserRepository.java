package com.examguard.modules.users.repository;

import com.examguard.modules.users.entity.UserEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<UserEntity, UUID> {

    @EntityGraph(attributePaths = {"profile", "roles", "roles.permissions"})
    Optional<UserEntity> findWithSecurityByUsernameIgnoreCase(String username);

    @EntityGraph(attributePaths = {"profile", "roles", "roles.permissions"})
    Optional<UserEntity> findWithSecurityByEmailIgnoreCase(String email);

    @EntityGraph(attributePaths = {"profile", "roles", "roles.permissions"})
    Optional<UserEntity> findWithSecurityById(UUID id);

    boolean existsByUsernameIgnoreCase(String username);
    boolean existsByEmailIgnoreCase(String email);

    @Query("""
            SELECT DISTINCT u FROM UserEntity u
            LEFT JOIN u.profile p
            LEFT JOIN u.roles r
            WHERE (:q IS NULL OR LOWER(u.username) LIKE :q OR LOWER(u.email) LIKE :q
                   OR LOWER(p.fullName) LIKE :q OR LOWER(COALESCE(p.studentOrStaffCode, '')) LIKE :q)
              AND (:status IS NULL OR u.status = :status)
              AND (:roleCode IS NULL OR r.code = :roleCode)
            """)
    @EntityGraph(attributePaths = {"profile", "roles"})
    Page<UserEntity> search(
            @Param("q") String queryLike,
            @Param("status") String status,
            @Param("roleCode") String roleCode,
            Pageable pageable
    );
}

