package com.examguard.modules.face.repository;

import com.examguard.modules.face.entity.LivenessLogEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface LivenessLogRepository extends JpaRepository<LivenessLogEntity, UUID> {

    Optional<LivenessLogEntity> findByIdAndChallengeNonce(UUID id, String challengeNonce);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE LivenessLogEntity l
               SET l.usedAt = :now
             WHERE l.id = :id
               AND l.challengeNonce = :nonce
               AND l.userId = :userId
               AND l.attemptId = :attemptId
               AND l.usedAt IS NULL
               AND l.challengeExpiresAt >= :now
            """)
    int consumeChallengeAtomically(
            @Param("id") UUID id,
            @Param("nonce") String nonce,
            @Param("userId") UUID userId,
            @Param("attemptId") UUID attemptId,
            @Param("now") Instant now
    );
}
