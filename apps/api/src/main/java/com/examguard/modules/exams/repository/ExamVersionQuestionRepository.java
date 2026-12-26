package com.examguard.modules.exams.repository;

import com.examguard.modules.exams.entity.ExamVersionQuestionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ExamVersionQuestionRepository extends JpaRepository<ExamVersionQuestionEntity, UUID> {
    List<ExamVersionQuestionEntity> findByExamVersionIdAndVariantCodeOrderByDisplayOrderAsc(UUID examVersionId, String variantCode);
    List<ExamVersionQuestionEntity> findByExamVersionIdOrderByVariantCodeAscDisplayOrderAsc(UUID examVersionId);
    long countByExamVersionIdAndVariantCode(UUID examVersionId, String variantCode);
    void deleteByExamVersionId(UUID examVersionId);
    boolean existsBySourceQuestionId(UUID sourceQuestionId);
}

