package com.examguard.modules.control.repository;

import com.examguard.modules.control.entity.AttemptInterventionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AttemptInterventionRepository extends JpaRepository<AttemptInterventionEntity, UUID> {
    List<AttemptInterventionEntity> findByAttemptIdOrderByCreatedAtDesc(UUID attemptId);
    List<AttemptInterventionEntity> findBySessionIdOrderByCreatedAtDesc(UUID sessionId);
}

