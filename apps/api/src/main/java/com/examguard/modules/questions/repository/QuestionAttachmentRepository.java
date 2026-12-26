package com.examguard.modules.questions.repository;

import com.examguard.modules.questions.entity.QuestionAttachmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface QuestionAttachmentRepository extends JpaRepository<QuestionAttachmentEntity, UUID> {
    List<QuestionAttachmentEntity> findByQuestionVersionIdOrderByCreatedAtAsc(UUID questionVersionId);
}

