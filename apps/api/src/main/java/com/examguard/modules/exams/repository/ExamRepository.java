package com.examguard.modules.exams.repository;

import com.examguard.modules.exams.entity.ExamEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

public interface ExamRepository extends JpaRepository<ExamEntity, UUID>, JpaSpecificationExecutor<ExamEntity> {
    boolean existsByCodeIgnoreCase(String code);
}

