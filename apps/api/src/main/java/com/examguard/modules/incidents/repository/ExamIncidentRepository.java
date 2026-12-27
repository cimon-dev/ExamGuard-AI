package com.examguard.modules.incidents.repository;

import com.examguard.modules.incidents.entity.ExamIncidentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.UUID;

public interface ExamIncidentRepository extends JpaRepository<ExamIncidentEntity, UUID>, JpaSpecificationExecutor<ExamIncidentEntity> {
    List<ExamIncidentEntity> findBySessionIdOrderByOpenedAtDesc(UUID sessionId);
    List<ExamIncidentEntity> findByAttemptIdOrderByOpenedAtDesc(UUID attemptId);
    long countBySessionIdAndStatusNotIn(UUID sessionId, List<String> closedStatuses);
}

