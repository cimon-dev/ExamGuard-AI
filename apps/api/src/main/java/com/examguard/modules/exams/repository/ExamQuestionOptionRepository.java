package com.examguard.modules.exams.repository;

import com.examguard.modules.exams.entity.ExamQuestionOptionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ExamQuestionOptionRepository extends JpaRepository<ExamQuestionOptionEntity, UUID> {
    List<ExamQuestionOptionEntity> findByExamVersionQuestionIdOrderByDisplayOrderAsc(UUID examVersionQuestionId);
    List<ExamQuestionOptionEntity> findByExamVersionQuestionIdInOrderByDisplayOrderAsc(List<UUID> examVersionQuestionIds);
}

