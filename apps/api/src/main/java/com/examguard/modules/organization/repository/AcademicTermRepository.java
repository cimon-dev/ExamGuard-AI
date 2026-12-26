package com.examguard.modules.organization.repository;

import com.examguard.modules.organization.entity.AcademicTermEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AcademicTermRepository extends JpaRepository<AcademicTermEntity, UUID> {
    boolean existsByOrganizationIdAndCodeIgnoreCase(UUID organizationId, String code);
    List<AcademicTermEntity> findAllByOrderByStartDateDesc();
}

