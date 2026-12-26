package com.examguard.modules.attempts.repository;

import com.examguard.modules.attempts.entity.AttemptDeviceSessionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AttemptDeviceSessionRepository extends JpaRepository<AttemptDeviceSessionEntity, UUID> {
    List<AttemptDeviceSessionEntity> findByAttemptIdAndActiveTrue(UUID attemptId);
    List<AttemptDeviceSessionEntity> findByAttemptIdOrderByConnectedAtDesc(UUID attemptId);
}

