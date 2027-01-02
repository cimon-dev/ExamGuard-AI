package com.examguard.modules.sessions.repository;

import com.examguard.modules.sessions.entity.ExamSessionProctorEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExamSessionProctorRepository extends JpaRepository<ExamSessionProctorEntity, UUID> {
    List<ExamSessionProctorEntity> findBySessionIdOrderByAssignedAtAsc(UUID sessionId);
    List<ExamSessionProctorEntity> findByUserIdOrderByAssignedAtDesc(UUID userId);
    Optional<ExamSessionProctorEntity> findBySessionIdAndUserId(UUID sessionId, UUID userId);
    boolean existsBySessionIdAndUserId(UUID sessionId, UUID userId);
    boolean existsBySessionIdAndUserIdAndRoleType(UUID sessionId, UUID userId, String roleType);
}

