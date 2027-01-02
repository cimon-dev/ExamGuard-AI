package com.examguard.modules.sessions.service;

import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.modules.sessions.entity.ExamSessionEntity;
import com.examguard.modules.sessions.repository.ExamSessionProctorRepository;
import com.examguard.modules.sessions.repository.ExamSessionRepository;
import com.examguard.modules.sessions.repository.ExamSessionStudentRepository;
import com.examguard.security.ExamGuardPrincipal;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Single source of truth for exam-session data scope (Master Spec v2 §3 #6).
 * Permissions say WHAT a role may do; this guard says ON WHICH sessions.
 */
@Component
public class SessionAccessGuard {

    private static final String TEACHER_ROLE = "TEACHER";

    private final ExamSessionRepository sessionRepository;
    private final ExamSessionProctorRepository proctorRepository;
    private final ExamSessionStudentRepository sessionStudentRepository;

    public SessionAccessGuard(
            ExamSessionRepository sessionRepository,
            ExamSessionProctorRepository proctorRepository,
            ExamSessionStudentRepository sessionStudentRepository
    ) {
        this.sessionRepository = sessionRepository;
        this.proctorRepository = proctorRepository;
        this.sessionStudentRepository = sessionStudentRepository;
    }

    /** ADMIN, the session creator, or anyone assigned to the session (TEACHER or PROCTOR). */
    public void enforceView(ExamGuardPrincipal actor, UUID sessionId) {
        if (isAdminOrCreator(actor, sessionId)
                || proctorRepository.existsBySessionIdAndUserId(sessionId, actor.userId())) {
            return;
        }
        throw new AppException(ErrorCode.ACCESS_DENIED, "Not assigned to this exam session");
    }

    /** ADMIN, the session creator, or a co-teacher. A PROCTOR assignment is not enough. */
    public void enforceManage(ExamGuardPrincipal actor, UUID sessionId) {
        if (!canManage(actor, sessionId)) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "Not allowed to manage this exam session");
        }
    }

    /** ADMIN, or staff of a session that the student sits in. */
    public void enforceViewStudent(ExamGuardPrincipal actor, UUID studentId) {
        if (!actor.hasRole("ADMIN") && !sessionStudentRepository.isStudentOfStaff(studentId, actor.userId())) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "Student is not in any of your exam sessions");
        }
    }

    public boolean canManage(ExamGuardPrincipal actor, UUID sessionId) {
        return isAdminOrCreator(actor, sessionId)
                || proctorRepository.existsBySessionIdAndUserIdAndRoleType(sessionId, actor.userId(), TEACHER_ROLE);
    }

    private boolean isAdminOrCreator(ExamGuardPrincipal actor, UUID sessionId) {
        return actor.hasRole("ADMIN")
                || sessionRepository.findById(sessionId)
                        .map(ExamSessionEntity::getCreatedBy)
                        .filter(actor.userId()::equals)
                        .isPresent();
    }
}
