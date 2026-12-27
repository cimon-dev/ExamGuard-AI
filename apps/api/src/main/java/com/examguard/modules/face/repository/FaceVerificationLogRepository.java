package com.examguard.modules.face.repository;

import com.examguard.modules.face.entity.FaceVerificationLogEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface FaceVerificationLogRepository extends JpaRepository<FaceVerificationLogEntity, UUID> {
    long countByAttemptIdAndPhaseAndDecisionIn(UUID attemptId, String phase, Collection<String> decisions);
    List<FaceVerificationLogEntity> findByAttemptIdOrderByCreatedAtDesc(UUID attemptId);
}
