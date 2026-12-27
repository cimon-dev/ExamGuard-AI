package com.examguard.modules.incidents.repository;

import com.examguard.modules.incidents.entity.IncidentEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface IncidentEventRepository extends JpaRepository<IncidentEventEntity, UUID> {
    List<IncidentEventEntity> findByIncidentIdOrderByCreatedAtAsc(UUID incidentId);
}

