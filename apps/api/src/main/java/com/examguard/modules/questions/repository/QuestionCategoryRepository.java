package com.examguard.modules.questions.repository;

import com.examguard.modules.questions.entity.QuestionCategoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface QuestionCategoryRepository extends JpaRepository<QuestionCategoryEntity, UUID> {
    List<QuestionCategoryEntity> findBySubjectIdOrderByCodeAsc(UUID subjectId);
    List<QuestionCategoryEntity> findAllByOrderByCodeAsc();
    boolean existsBySubjectIdAndCodeIgnoreCase(UUID subjectId, String code);
}

