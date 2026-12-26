package com.examguard.modules.sessions.repository;

import com.examguard.modules.sessions.entity.ExamSessionPolicyVersionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExamSessionPolicyVersionRepository extends JpaRepository<ExamSessionPolicyVersionEntity, UUID> {
    Optional<ExamSessionPolicyVersionEntity> findBySessionIdAndVersionNo(UUID sessionId, int versionNo);
    List<ExamSessionPolicyVersionEntity> findBySessionIdOrderByVersionNoDesc(UUID sessionId);
}

