package com.examguard.modules.questions.repository;

import com.examguard.modules.questions.entity.QuestionOptionVersionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface QuestionOptionVersionRepository extends JpaRepository<QuestionOptionVersionEntity, UUID> {
    List<QuestionOptionVersionEntity> findByQuestionVersionIdOrderBySortOrderAsc(UUID questionVersionId);
}

