package com.examguard.modules.exams.service;

import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.modules.exams.entity.ExamEntity;
import com.examguard.modules.exams.entity.ExamVersionEntity;
import com.examguard.modules.exams.repository.ExamRepository;
import com.examguard.security.ExamGuardPrincipal;
import org.springframework.stereotype.Component;

/**
 * Exam papers carry the answer key, so only the owner and ADMIN may open or use them.
 */
@Component
public class ExamAccessGuard {

    private final ExamRepository examRepository;

    public ExamAccessGuard(ExamRepository examRepository) {
        this.examRepository = examRepository;
    }

    public void enforceOwner(ExamGuardPrincipal actor, ExamEntity exam) {
        if (!actor.hasRole("ADMIN") && !exam.getOwnerId().equals(actor.userId())) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "Only exam owner or ADMIN can access this exam");
        }
    }

    public void enforceVersionUsable(ExamGuardPrincipal actor, ExamVersionEntity version) {
        ExamEntity exam = examRepository.findById(version.getExamId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Exam not found"));
        enforceOwner(actor, exam);
    }
}
