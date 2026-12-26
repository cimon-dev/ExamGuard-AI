package com.examguard.modules.organization.repository;

import com.examguard.modules.organization.entity.ClassEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ClassRepository extends JpaRepository<ClassEntity, UUID> {
    boolean existsByCodeIgnoreCase(String code);
    List<ClassEntity> findAllByOrderByCreatedAtDesc();
}

