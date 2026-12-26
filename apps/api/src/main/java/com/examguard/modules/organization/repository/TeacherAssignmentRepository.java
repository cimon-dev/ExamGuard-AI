package com.examguard.modules.organization.repository;

import com.examguard.modules.organization.entity.TeacherAssignmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TeacherAssignmentRepository extends JpaRepository<TeacherAssignmentEntity, UUID> {
    List<TeacherAssignmentEntity> findByClassIdAndStatusOrderByAssignedAtAsc(UUID classId, String status);
    Optional<TeacherAssignmentEntity> findByClassIdAndTeacherId(UUID classId, UUID teacherId);
}

