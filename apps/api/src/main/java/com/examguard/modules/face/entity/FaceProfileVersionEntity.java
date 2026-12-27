package com.examguard.modules.face.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "face_profile_versions")
public class FaceProfileVersionEntity {

    @Id
    private UUID id;

    @Column(name = "face_profile_id", nullable = false)
    private UUID faceProfileId;

    @Column(name = "version_no", nullable = false)
    private int versionNo;

    @Column(name = "encrypted_embedding", columnDefinition = "bytea")
    private byte[] encryptedEmbedding;

    @Column(name = "encryption_key_version", nullable = false)
    private short encryptionKeyVersion;

    @Column(name = "model_registry_id")
    private UUID modelRegistryId;

    @Column(name = "quality_score", precision = 5, scale = 4)
    private BigDecimal qualityScore;

    @Column(name = "replaced_reason", length = 255)
    private String replacedReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getFaceProfileId() { return faceProfileId; }
    public void setFaceProfileId(UUID faceProfileId) { this.faceProfileId = faceProfileId; }
    public int getVersionNo() { return versionNo; }
    public void setVersionNo(int versionNo) { this.versionNo = versionNo; }
    public byte[] getEncryptedEmbedding() { return encryptedEmbedding; }
    public void setEncryptedEmbedding(byte[] encryptedEmbedding) { this.encryptedEmbedding = encryptedEmbedding; }
    public short getEncryptionKeyVersion() { return encryptionKeyVersion; }
    public void setEncryptionKeyVersion(short encryptionKeyVersion) { this.encryptionKeyVersion = encryptionKeyVersion; }
    public UUID getModelRegistryId() { return modelRegistryId; }
    public void setModelRegistryId(UUID modelRegistryId) { this.modelRegistryId = modelRegistryId; }
    public BigDecimal getQualityScore() { return qualityScore; }
    public void setQualityScore(BigDecimal qualityScore) { this.qualityScore = qualityScore; }
    public String getReplacedReason() { return replacedReason; }
    public void setReplacedReason(String replacedReason) { this.replacedReason = replacedReason; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
