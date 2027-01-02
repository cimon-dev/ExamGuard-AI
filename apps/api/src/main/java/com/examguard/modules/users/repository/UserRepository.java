package com.examguard.modules.users.repository;

import com.examguard.modules.users.entity.UserEntity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<UserEntity, UUID>, JpaSpecificationExecutor<UserEntity> {

    @EntityGraph(attributePaths = {"profile", "roles", "roles.permissions"})
    Optional<UserEntity> findWithSecurityByUsernameIgnoreCase(String username);

    @EntityGraph(attributePaths = {"profile", "roles", "roles.permissions"})
    Optional<UserEntity> findWithSecurityByEmailIgnoreCase(String email);

    @EntityGraph(attributePaths = {"profile", "roles", "roles.permissions"})
    Optional<UserEntity> findWithSecurityById(UUID id);

    @EntityGraph(attributePaths = "profile")
    List<UserEntity> findWithProfileByIdIn(Collection<UUID> ids);

    boolean existsByUsernameIgnoreCase(String username);
    boolean existsByEmailIgnoreCase(String email);

    @Query("SELECT CASE WHEN COUNT(p) > 0 THEN true ELSE false END FROM UserProfileEntity p WHERE LOWER(p.studentOrStaffCode) = LOWER(:code)")
    boolean existsByStudentOrStaffCodeIgnoreCase(@Param("code") String code);
}
