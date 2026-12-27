package com.examguard.modules.incidents.repository;

import com.examguard.modules.incidents.entity.IncidentActionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface IncidentActionRepository extends JpaRepository<IncidentActionEntity, UUID> {
    List<IncidentActionEntity> findByIncidentIdOrderByCreatedAtDesc(UUID incidentId);
}

