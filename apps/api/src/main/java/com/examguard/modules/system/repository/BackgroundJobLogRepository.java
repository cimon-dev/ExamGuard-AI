package com.examguard.modules.system.repository;

import com.examguard.modules.system.entity.BackgroundJobLogEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface BackgroundJobLogRepository extends JpaRepository<BackgroundJobLogEntity, UUID> {
    List<BackgroundJobLogEntity> findTop30ByOrderByStartedAtDesc();
}

