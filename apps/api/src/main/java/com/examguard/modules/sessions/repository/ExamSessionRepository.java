package com.examguard.modules.sessions.repository;

import com.examguard.modules.sessions.entity.ExamSessionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface ExamSessionRepository extends JpaRepository<ExamSessionEntity, UUID>, JpaSpecificationExecutor<ExamSessionEntity> {
    boolean existsByCodeIgnoreCase(String code);

    /** Held while a session changes status, so no attempt can start unseen by the bulk action that goes with it. */
    @Query(value = "SELECT 1 FROM pg_advisory_xact_lock(hashtextextended('session-status/' || :sessionId, 0))", nativeQuery = true)
    int lockStatus(@Param("sessionId") String sessionId);

    /** False while the status is being changed. It never waits, because the caller already holds an attempt. */
    @Query(value = "SELECT pg_try_advisory_xact_lock_shared(hashtextextended('session-status/' || :sessionId, 0))", nativeQuery = true)
    boolean tryShareStatus(@Param("sessionId") String sessionId);
}

