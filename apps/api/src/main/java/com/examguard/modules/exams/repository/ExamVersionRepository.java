package com.examguard.modules.exams.repository;

import com.examguard.modules.exams.entity.ExamVersionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExamVersionRepository extends JpaRepository<ExamVersionEntity, UUID> {
    Optional<ExamVersionEntity> findByExamIdAndVersionNo(UUID examId, int versionNo);
    List<ExamVersionEntity> findByExamIdOrderByVersionNoDesc(UUID examId);
}

