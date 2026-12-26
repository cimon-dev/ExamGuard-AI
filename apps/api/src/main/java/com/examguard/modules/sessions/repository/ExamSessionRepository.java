package com.examguard.modules.sessions.repository;

import com.examguard.modules.sessions.entity.ExamSessionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

public interface ExamSessionRepository extends JpaRepository<ExamSessionEntity, UUID>, JpaSpecificationExecutor<ExamSessionEntity> {
    boolean existsByCodeIgnoreCase(String code);
}

