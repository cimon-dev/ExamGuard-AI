package com.examguard.modules.proctoring.repository;

import com.examguard.modules.proctoring.entity.EvidenceAssetEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface EvidenceAssetRepository extends JpaRepository<EvidenceAssetEntity, UUID> {
    List<EvidenceAssetEntity> findByStatusAndRetentionExpiresAtBefore(String status, Instant cutoff);
}
