package com.examguard.modules.attempts.repository;

import com.examguard.modules.attempts.entity.AttemptSnapshotEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AttemptSnapshotRepository extends JpaRepository<AttemptSnapshotEntity, UUID> {
    List<AttemptSnapshotEntity> findByAttemptIdOrderByCreatedAtDesc(UUID attemptId);
}

