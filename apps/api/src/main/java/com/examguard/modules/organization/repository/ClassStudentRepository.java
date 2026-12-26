package com.examguard.modules.organization.repository;

import com.examguard.modules.organization.entity.ClassStudentEntity;
import com.examguard.modules.organization.entity.ClassStudentId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ClassStudentRepository extends JpaRepository<ClassStudentEntity, ClassStudentId> {
    List<ClassStudentEntity> findByIdClassIdAndStatusOrderByEnrolledAtAsc(UUID classId, String status);
}

