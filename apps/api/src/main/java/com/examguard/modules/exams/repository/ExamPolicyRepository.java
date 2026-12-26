package com.examguard.modules.exams.repository;

import com.examguard.modules.exams.entity.ExamPolicyEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ExamPolicyRepository extends JpaRepository<ExamPolicyEntity, UUID> {
    boolean existsByNameIgnoreCase(String name);
    List<ExamPolicyEntity> findAllByOrderByCreatedAtAsc();
}

