package com.examguard.modules.incidents.repository;

import com.examguard.modules.incidents.entity.RecoveryActionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface RecoveryActionRepository extends JpaRepository<RecoveryActionEntity, UUID> {
    List<RecoveryActionEntity> findByIncidentIdOrderByCreatedAtDesc(UUID incidentId);
    List<RecoveryActionEntity> findByAttemptIdOrderByCreatedAtDesc(UUID attemptId);
}

