package com.examguard.modules.attempts.repository;

import com.examguard.modules.attempts.entity.AnswerHistoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AnswerHistoryRepository extends JpaRepository<AnswerHistoryEntity, UUID> {
    Optional<AnswerHistoryEntity> findByIdempotencyKey(String idempotencyKey);
    List<AnswerHistoryEntity> findByAttemptIdOrderByRecordedAtAsc(UUID attemptId);
    long countByAttemptId(UUID attemptId);
}

