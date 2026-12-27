package com.examguard.modules.proctoring.repository;

import com.examguard.modules.proctoring.entity.ProctoringReviewEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ProctoringReviewRepository extends JpaRepository<ProctoringReviewEntity, UUID> {
    List<ProctoringReviewEntity> findByAttemptIdOrderByCreatedAtDesc(UUID attemptId);
    List<ProctoringReviewEntity> findByAlertIdOrderByCreatedAtDesc(UUID alertId);
}
