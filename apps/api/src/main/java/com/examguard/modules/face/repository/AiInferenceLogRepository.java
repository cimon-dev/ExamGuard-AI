package com.examguard.modules.face.repository;

import com.examguard.modules.face.entity.AiInferenceLogEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AiInferenceLogRepository extends JpaRepository<AiInferenceLogEntity, UUID> {
}
