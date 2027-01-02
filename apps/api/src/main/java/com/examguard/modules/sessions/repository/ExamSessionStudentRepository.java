package com.examguard.modules.sessions.repository;

import com.examguard.modules.sessions.entity.ExamSessionStudentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExamSessionStudentRepository extends JpaRepository<ExamSessionStudentEntity, UUID> {
    List<ExamSessionStudentEntity> findBySessionIdOrderByAssignedAtAsc(UUID sessionId);
    List<ExamSessionStudentEntity> findByStudentIdOrderByAssignedAtDesc(UUID studentId);
    Optional<ExamSessionStudentEntity> findBySessionIdAndStudentId(UUID sessionId, UUID studentId);
    long countBySessionIdAndAccessStatusNot(UUID sessionId, String excludedStatus);

    /** Uses up a granted retake. Returns 0 when there is none, also when staff locked the student meanwhile. */
    @Modifying(clearAutomatically = false, flushAutomatically = true)
    @Query("UPDATE ExamSessionStudentEntity s SET s.accessStatus = 'ALLOWED' WHERE s.id = :id AND s.accessStatus = 'RETAKE_GRANTED'")
    int consumeRetake(@Param("id") UUID id);

    /** Whether the student sits in a session that this person created or is assigned to. */
    @Query("""
            SELECT COUNT(st) > 0 FROM ExamSessionStudentEntity st, ExamSessionEntity s
            WHERE s.id = st.sessionId AND st.studentId = :studentId AND st.accessStatus <> 'REMOVED'
              AND (s.createdBy = :staffId OR EXISTS (
                  SELECT 1 FROM ExamSessionProctorEntity p WHERE p.sessionId = s.id AND p.userId = :staffId))
            """)
    boolean isStudentOfStaff(@Param("studentId") UUID studentId, @Param("staffId") UUID staffId);
}

