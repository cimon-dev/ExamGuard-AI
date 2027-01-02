package com.examguard.modules.face.repository;

import com.examguard.modules.face.entity.FaceVerificationLogEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface FaceVerificationLogRepository extends JpaRepository<FaceVerificationLogEntity, UUID> {
    long countByAttemptIdAndPhaseAndDecisionIn(UUID attemptId, String phase, Collection<String> decisions);
    long countByAttemptIdAndPhaseAndDecisionInAndCreatedAtGreaterThanEqual(
            UUID attemptId, String phase, Collection<String> decisions, Instant since);
    List<FaceVerificationLogEntity> findByAttemptIdOrderByCreatedAtDesc(UUID attemptId);
}
