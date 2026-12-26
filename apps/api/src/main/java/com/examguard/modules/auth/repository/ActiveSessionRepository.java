package com.examguard.modules.auth.repository;

import com.examguard.modules.auth.entity.ActiveSessionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ActiveSessionRepository extends JpaRepository<ActiveSessionEntity, UUID> {
    Optional<ActiveSessionEntity> findByTokenFamilyId(UUID tokenFamilyId);
    List<ActiveSessionEntity> findByUserIdAndRevokedAtIsNullOrderByLastSeenAtDesc(UUID userId);
}

