package com.examguard.modules.organization.repository;

import com.examguard.modules.organization.entity.OrganizationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface OrganizationRepository extends JpaRepository<OrganizationEntity, UUID> {
    boolean existsByCodeIgnoreCase(String code);
    List<OrganizationEntity> findAllByOrderByCodeAsc();
}

