package com.examguard.modules.incidents.repository;

import com.examguard.modules.incidents.entity.IncidentAssignmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface IncidentAssignmentRepository extends JpaRepository<IncidentAssignmentEntity, UUID> {
    List<IncidentAssignmentEntity> findByIncidentIdOrderByAssignedAtDesc(UUID incidentId);
    List<IncidentAssignmentEntity> findByIncidentIdAndUnassignedAtIsNull(UUID incidentId);
}

