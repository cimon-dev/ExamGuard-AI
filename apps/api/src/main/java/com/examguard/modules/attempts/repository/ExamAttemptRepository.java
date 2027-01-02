package com.examguard.modules.attempts.repository;

import com.examguard.modules.attempts.entity.ExamAttemptEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExamAttemptRepository extends JpaRepository<ExamAttemptEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM ExamAttemptEntity a WHERE a.id = :id")
    Optional<ExamAttemptEntity> findByIdForUpdate(@Param("id") UUID id);

    /** One student enters one session at a time, so a double click or a second tab finds the attempt the first created. */
    @Query(value = "SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(:sessionAndStudent, 0))", nativeQuery = true)
    int lockEntry(@Param("sessionAndStudent") String sessionAndStudent);

    /** Held while a student enters and while staff change what the student may do, so neither overwrites the other. */
    default void lockEntry(UUID sessionId, UUID studentId) {
        lockEntry(sessionId + "/" + studentId);
    }

    List<ExamAttemptEntity> findBySessionIdOrderByCreatedAtDesc(UUID sessionId);

    List<ExamAttemptEntity> findBySessionIdAndStudentIdOrderByAttemptNoDesc(UUID sessionId, UUID studentId);

    List<ExamAttemptEntity> findBySessionIdAndStatusIn(UUID sessionId, List<String> statuses);

    /** Bulk actions lock these one by one. Loading the rows first would keep versions that running exams outdate. */
    @Query("SELECT a.id FROM ExamAttemptEntity a WHERE a.sessionId = :sessionId AND a.status IN :statuses ORDER BY a.id")
    List<UUID> findIdsBySessionIdAndStatusIn(@Param("sessionId") UUID sessionId, @Param("statuses") Collection<String> statuses);

    boolean existsBySessionIdAndStatusIn(UUID sessionId, List<String> statuses);

    /** A paused attempt can be resumed after its session ended; one that nobody resumed for long stops counting. */
    @Query("""
            SELECT COUNT(a) > 0 FROM ExamAttemptEntity a, ExamSessionEntity s
            WHERE s.id = a.sessionId AND a.studentId = :studentId
              AND (a.status IN ('IN_PROGRESS', 'INTERRUPTED', 'RECONNECTING') OR (a.status = 'PAUSED' AND (s.endsAt > :pausedCutoff OR a.pausedAt > :pausedCutoff)))
            """)
    boolean isSittingAnExam(@Param("studentId") UUID studentId, @Param("pausedCutoff") Instant pausedCutoff);

    @Query(value = """
            SELECT a.id FROM exam_attempts a
            JOIN exam_sessions s ON s.id = a.session_id
            WHERE a.status IN ('IN_PROGRESS', 'INTERRUPTED', 'RECONNECTING')
              AND a.deadline_at IS NOT NULL
              AND (a.deadline_at + make_interval(secs => s.grace_period_seconds)) <= :now
            ORDER BY a.deadline_at ASC
            LIMIT 100
            """, nativeQuery = true)
    List<UUID> findExpiredIdsForAutoSubmit(@Param("now") Instant now);
}

