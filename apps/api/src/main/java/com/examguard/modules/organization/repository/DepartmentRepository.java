package com.examguard.modules.organization.repository;

import com.examguard.modules.organization.entity.DepartmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface DepartmentRepository extends JpaRepository<DepartmentEntity, UUID> {
    boolean existsByOrganizationIdAndCodeIgnoreCase(UUID organizationId, String code);
    List<DepartmentEntity> findAllByOrderByCodeAsc();
    List<DepartmentEntity> findByOrganizationIdOrderByCodeAsc(UUID organizationId);
}

