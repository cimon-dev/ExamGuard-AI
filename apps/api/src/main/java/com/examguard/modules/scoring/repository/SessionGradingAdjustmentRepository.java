package com.examguard.modules.scoring.repository;

import com.examguard.modules.scoring.entity.SessionGradingAdjustmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface SessionGradingAdjustmentRepository extends JpaRepository<SessionGradingAdjustmentEntity, UUID> {

    List<SessionGradingAdjustmentEntity> findBySessionIdOrderByCreatedAtAsc(UUID sessionId);

    /** Waits for running submissions of the session and holds new ones back until this transaction ends. */
    @Query(value = "SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(:sessionId, 0))", nativeQuery = true)
    int lockGrading(@Param("sessionId") String sessionId);

    /** Submissions do not block each other, only a running correction. */
    @Query(value = "SELECT 1 FROM pg_advisory_xact_lock_shared(hashtextextended(:sessionId, 0))", nativeQuery = true)
    int lockGradingShared(@Param("sessionId") String sessionId);
}
