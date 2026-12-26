package com.examguard.modules.questions.repository;

import com.examguard.modules.questions.entity.QuestionTagEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface QuestionTagRepository extends JpaRepository<QuestionTagEntity, UUID> {
    List<QuestionTagEntity> findByQuestionIdOrderByTagNameAsc(UUID questionId);
    void deleteByQuestionId(UUID questionId);
}

