package com.examguard.modules.proctoring.repository;

import com.examguard.modules.proctoring.entity.ProctoringEventEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ProctoringEventRepository extends JpaRepository<ProctoringEventEntity, UUID> {
    boolean existsByAttemptIdAndSourceAndSequenceNo(UUID attemptId, String source, Long sequenceNo);
    List<ProctoringEventEntity> findByAttemptIdOrderByServerTimestampDesc(UUID attemptId, Pageable pageable);
    List<ProctoringEventEntity> findByAttemptIdAndSourceOrderByServerTimestampDesc(UUID attemptId, String source, Pageable pageable);
    long countByAttemptIdAndEventType(UUID attemptId, String eventType);
}
