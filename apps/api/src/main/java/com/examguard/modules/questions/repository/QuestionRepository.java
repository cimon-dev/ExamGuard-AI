package com.examguard.modules.questions.repository;

import com.examguard.modules.questions.entity.QuestionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.UUID;

public interface QuestionRepository extends JpaRepository<QuestionEntity, UUID>, JpaSpecificationExecutor<QuestionEntity> {
    List<QuestionEntity> findBySubjectIdAndStatus(UUID subjectId, String status);
}

