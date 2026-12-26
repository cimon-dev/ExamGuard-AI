package com.examguard.modules.scoring.repository;

import com.examguard.modules.scoring.entity.ExamResultEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExamResultRepository extends JpaRepository<ExamResultEntity, UUID> {
    Optional<ExamResultEntity> findByAttemptId(UUID attemptId);
    List<ExamResultEntity> findBySessionIdOrderByScoredAtDesc(UUID sessionId);
    List<ExamResultEntity> findByStudentIdOrderByScoredAtDesc(UUID studentId);
}

