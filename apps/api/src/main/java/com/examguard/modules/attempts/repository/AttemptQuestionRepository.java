package com.examguard.modules.attempts.repository;

import com.examguard.modules.attempts.entity.AttemptQuestionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AttemptQuestionRepository extends JpaRepository<AttemptQuestionEntity, UUID> {
    List<AttemptQuestionEntity> findByAttemptIdOrderByDisplayOrderAsc(UUID attemptId);
    Optional<AttemptQuestionEntity> findByAttemptIdAndExamVersionQuestionId(UUID attemptId, UUID examVersionQuestionId);
}

