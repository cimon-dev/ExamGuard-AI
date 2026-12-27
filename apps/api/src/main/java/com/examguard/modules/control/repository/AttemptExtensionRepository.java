package com.examguard.modules.control.repository;

import com.examguard.modules.control.entity.AttemptExtensionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AttemptExtensionRepository extends JpaRepository<AttemptExtensionEntity, UUID> {
    List<AttemptExtensionEntity> findByAttemptIdOrderByCreatedAtDesc(UUID attemptId);
    List<AttemptExtensionEntity> findBySessionIdOrderByCreatedAtDesc(UUID sessionId);
}

