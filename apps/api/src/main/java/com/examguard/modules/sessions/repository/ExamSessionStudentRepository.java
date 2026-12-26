package com.examguard.modules.sessions.repository;

import com.examguard.modules.sessions.entity.ExamSessionStudentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExamSessionStudentRepository extends JpaRepository<ExamSessionStudentEntity, UUID> {
    List<ExamSessionStudentEntity> findBySessionIdOrderByAssignedAtAsc(UUID sessionId);
    List<ExamSessionStudentEntity> findByStudentIdOrderByAssignedAtDesc(UUID studentId);
    Optional<ExamSessionStudentEntity> findBySessionIdAndStudentId(UUID sessionId, UUID studentId);
    long countBySessionIdAndAccessStatusNot(UUID sessionId, String excludedStatus);
}

