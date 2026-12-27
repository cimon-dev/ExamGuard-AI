package com.examguard.modules.face.repository;

import com.examguard.modules.face.entity.FaceProfileVersionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface FaceProfileVersionRepository extends JpaRepository<FaceProfileVersionEntity, UUID> {
    List<FaceProfileVersionEntity> findByFaceProfileIdOrderByVersionNoDesc(UUID faceProfileId);
    long countByFaceProfileId(UUID faceProfileId);

    @Modifying
    @Query("UPDATE FaceProfileVersionEntity v SET v.encryptedEmbedding = NULL WHERE v.faceProfileId = :profileId")
    int purgeEmbeddingsByFaceProfileId(@Param("profileId") UUID profileId);
}
