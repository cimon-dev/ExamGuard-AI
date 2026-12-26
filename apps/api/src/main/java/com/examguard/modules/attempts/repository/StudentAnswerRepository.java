package com.examguard.modules.attempts.repository;

import com.examguard.modules.attempts.entity.StudentAnswerEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StudentAnswerRepository extends JpaRepository<StudentAnswerEntity, UUID> {
    List<StudentAnswerEntity> findByAttemptId(UUID attemptId);
    Optional<StudentAnswerEntity> findByAttemptIdAndExamVersionQuestionId(UUID attemptId, UUID examVersionQuestionId);
}

