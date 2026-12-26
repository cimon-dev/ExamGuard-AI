package com.examguard.modules.questions.repository;

import com.examguard.modules.questions.entity.QuestionVersionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QuestionVersionRepository extends JpaRepository<QuestionVersionEntity, UUID> {
    Optional<QuestionVersionEntity> findByQuestionIdAndVersionNo(UUID questionId, int versionNo);
    List<QuestionVersionEntity> findByQuestionIdOrderByVersionNoDesc(UUID questionId);
}

