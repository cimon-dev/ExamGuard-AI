package com.examguard.modules.attempts.repository;

import com.examguard.modules.attempts.entity.ExamAttemptEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExamAttemptRepository extends JpaRepository<ExamAttemptEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM ExamAttemptEntity a WHERE a.id = :id")
    Optional<ExamAttemptEntity> findByIdForUpdate(@Param("id") UUID id);

    List<ExamAttemptEntity> findBySessionIdOrderByCreatedAtDesc(UUID sessionId);

    List<ExamAttemptEntity> findBySessionIdAndStudentIdOrderByAttemptNoDesc(UUID sessionId, UUID studentId);

    List<ExamAttemptEntity> findBySessionIdAndStatusIn(UUID sessionId, List<String> statuses);

    boolean existsBySessionIdAndStatusIn(UUID sessionId, List<String> statuses);

    @Query(value = """
            SELECT a.* FROM exam_attempts a
            JOIN exam_sessions s ON s.id = a.session_id
            WHERE a.status IN ('IN_PROGRESS', 'INTERRUPTED', 'RECONNECTING')
              AND a.deadline_at IS NOT NULL
              AND (a.deadline_at + make_interval(secs => s.grace_period_seconds)) <= :now
            ORDER BY a.deadline_at ASC
            FOR UPDATE OF a SKIP LOCKED
            LIMIT 100
            """, nativeQuery = true)
    List<ExamAttemptEntity> findExpiredForAutoSubmit(@Param("now") Instant now);
}

