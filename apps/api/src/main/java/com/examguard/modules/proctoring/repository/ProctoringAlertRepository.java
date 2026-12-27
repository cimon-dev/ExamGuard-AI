package com.examguard.modules.proctoring.repository;

import com.examguard.modules.proctoring.entity.ProctoringAlertEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProctoringAlertRepository extends JpaRepository<ProctoringAlertEntity, UUID> {
    List<ProctoringAlertEntity> findBySessionIdOrderByLastSeenAtDesc(UUID sessionId);
    List<ProctoringAlertEntity> findByAttemptIdOrderByLastSeenAtDesc(UUID attemptId);
    Optional<ProctoringAlertEntity> findFirstByAttemptIdAndAlertTypeAndStatusInOrderByLastSeenAtDesc(
            UUID attemptId, String alertType, List<String> statuses);
}
