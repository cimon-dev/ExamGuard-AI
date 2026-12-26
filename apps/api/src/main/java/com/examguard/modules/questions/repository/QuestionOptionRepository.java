package com.examguard.modules.questions.repository;

import com.examguard.modules.questions.entity.QuestionOptionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface QuestionOptionRepository extends JpaRepository<QuestionOptionEntity, UUID> {
    List<QuestionOptionEntity> findByQuestionIdOrderBySortOrderAsc(UUID questionId);
}

