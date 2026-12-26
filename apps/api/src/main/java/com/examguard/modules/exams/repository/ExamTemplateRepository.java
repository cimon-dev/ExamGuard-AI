package com.examguard.modules.exams.repository;

import com.examguard.modules.exams.entity.ExamTemplateEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ExamTemplateRepository extends JpaRepository<ExamTemplateEntity, UUID> {
    List<ExamTemplateEntity> findBySubjectIdOrderByCreatedAtDesc(UUID subjectId);
    List<ExamTemplateEntity> findAllByOrderByCreatedAtDesc();
}

