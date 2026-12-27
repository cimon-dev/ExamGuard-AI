package com.examguard.modules.face.repository;

import com.examguard.modules.face.entity.FaceProfileEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FaceProfileRepository extends JpaRepository<FaceProfileEntity, UUID> {
    Optional<FaceProfileEntity> findByUserId(UUID userId);

    @Query("""
            SELECT p FROM FaceProfileEntity p
            WHERE p.status <> 'PURGED'
              AND (
                (p.retentionExpiresAt IS NOT NULL AND p.retentionExpiresAt < :cutoff)
                OR p.status = 'REVOKED'
              )
            """)
    List<FaceProfileEntity> findEligibleForRetentionPurge(@Param("cutoff") Instant cutoff);
}
