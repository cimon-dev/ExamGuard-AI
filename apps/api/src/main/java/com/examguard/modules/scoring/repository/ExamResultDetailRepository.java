package com.examguard.modules.scoring.repository;

import com.examguard.modules.scoring.entity.ExamResultDetailEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ExamResultDetailRepository extends JpaRepository<ExamResultDetailEntity, UUID> {
    List<ExamResultDetailEntity> findByResultId(UUID resultId);
    List<ExamResultDetailEntity> findByResultIdIn(Collection<UUID> resultIds);
    void deleteByResultId(UUID resultId);
}

