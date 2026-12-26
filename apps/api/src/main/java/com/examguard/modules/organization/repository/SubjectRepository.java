package com.examguard.modules.organization.repository;

import com.examguard.modules.organization.entity.SubjectEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SubjectRepository extends JpaRepository<SubjectEntity, UUID> {
    boolean existsByCodeIgnoreCase(String code);
    List<SubjectEntity> findAllByOrderByCodeAsc();
}

