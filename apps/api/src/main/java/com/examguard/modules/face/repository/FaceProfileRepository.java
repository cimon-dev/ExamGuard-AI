package com.examguard.modules.face.repository;

import com.examguard.modules.face.entity.FaceProfileEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface FaceProfileRepository extends JpaRepository<FaceProfileEntity, UUID> {
    Optional<FaceProfileEntity> findByUserId(UUID userId);
}
