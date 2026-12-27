package com.examguard.modules.system.service;

import com.examguard.common.storage.MinioStorageService;
import com.examguard.modules.audit.service.AuditService;
import com.examguard.modules.face.entity.FaceProfileEntity;
import com.examguard.modules.face.repository.FaceProfileRepository;
import com.examguard.modules.proctoring.entity.EvidenceAssetEntity;
import com.examguard.modules.proctoring.repository.EvidenceAssetRepository;
import com.examguard.modules.system.dto.SystemDtos.RetentionRunResult;
import com.examguard.modules.system.entity.BackgroundJobLogEntity;
import com.examguard.modules.system.repository.BackgroundJobLogRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Privacy Retention & Deletion Scheduled Jobs (Luật BVDLCN 2025 — Master Spec v2 §3 #7 & §16).
 * Permanently purges expired evidence objects from MinIO and removes ciphertext embeddings for
 * expired or consent-revoked face profiles while preserving immutable audit & job logs.
 */
@Service
public class PrivacyRetentionJobService {

    private static final Logger log = LoggerFactory.getLogger(PrivacyRetentionJobService.class);

    private final EvidenceAssetRepository evidenceRepository;
    private final FaceProfileRepository faceProfileRepository;
    private final BackgroundJobLogRepository jobLogRepository;
    private final MinioStorageService storageService;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    public PrivacyRetentionJobService(
            EvidenceAssetRepository evidenceRepository,
            FaceProfileRepository faceProfileRepository,
            BackgroundJobLogRepository jobLogRepository,
            MinioStorageService storageService,
            AuditService auditService,
            ObjectMapper objectMapper
    ) {
        this.evidenceRepository = evidenceRepository;
        this.faceProfileRepository = faceProfileRepository;
        this.jobLogRepository = jobLogRepository;
        this.storageService = storageService;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
    }

    @Scheduled(cron = "${app.retention.cron:0 0 2 * * *}")
    public void runScheduledDailyRetention() {
        runAllRetentionJobs("SCHEDULED");
    }

    public RetentionRunResult runAllRetentionJobs(String trigger) {
        int evPurged = purgeExpiredEvidenceAssets(trigger);
        int fpPurged = purgeExpiredOrRevokedFaceProfiles(trigger);
        return new RetentionRunResult(evPurged, fpPurged, Instant.now());
    }

    @Transactional
    public int purgeExpiredEvidenceAssets(String trigger) {
        Instant startedAt = Instant.now();
        BackgroundJobLogEntity job = new BackgroundJobLogEntity();
        job.setId(UUID.randomUUID());
        job.setJobName("EVIDENCE_RETENTION_PURGE");
        job.setStartedAt(startedAt);
        job.setStatus("RUNNING");
        job.setProcessedCount(0);
        jobLogRepository.save(job);

        int purgedCount = 0;
        try {
            List<EvidenceAssetEntity> expired = evidenceRepository
                    .findByStatusAndRetentionExpiresAtBefore("ACTIVE", startedAt);

            for (EvidenceAssetEntity asset : expired) {
                storageService.deleteObject(asset.getStorageBucket(), asset.getObjectKey());
                Instant now = Instant.now();
                asset.setStatus("PURGED");
                asset.setPurgedAt(now);
                evidenceRepository.save(asset);
                purgedCount++;

                auditService.record(
                        "EVIDENCE_RETENTION_PURGED",
                        "EVIDENCE_ASSET",
                        asset.getId().toString(),
                        "Xóa tự động bằng chứng giám sát hết hạn lưu trữ (" + trigger + ")",
                        Map.of("status", "ACTIVE", "objectKey", asset.getObjectKey()),
                        Map.of("status", "PURGED", "purgedAt", now.toString())
                );
            }

            Instant finishedAt = Instant.now();
            job.setFinishedAt(finishedAt);
            job.setStatus("SUCCESS");
            job.setProcessedCount(purgedCount);
            job.setSummaryJson(writeJson(Map.of("trigger", trigger, "purgedEvidenceCount", purgedCount)));
            jobLogRepository.save(job);
            log.info("Evidence retention job completed [trigger={}, purged={}]", trigger, purgedCount);
            return purgedCount;
        } catch (Exception ex) {
            job.setFinishedAt(Instant.now());
            job.setStatus("FAILED");
            job.setProcessedCount(purgedCount);
            job.setErrorCode(ex.getClass().getSimpleName());
            jobLogRepository.save(job);
            log.error("Evidence retention job failed: {}", ex.getMessage());
            throw ex;
        }
    }

    @Transactional
    public int purgeExpiredOrRevokedFaceProfiles(String trigger) {
        Instant startedAt = Instant.now();
        BackgroundJobLogEntity job = new BackgroundJobLogEntity();
        job.setId(UUID.randomUUID());
        job.setJobName("FACE_PROFILE_RETENTION_PURGE");
        job.setStartedAt(startedAt);
        job.setStatus("RUNNING");
        job.setProcessedCount(0);
        jobLogRepository.save(job);

        int purgedCount = 0;
        try {
            List<FaceProfileEntity> eligible = faceProfileRepository.findEligibleForRetentionPurge(startedAt);
            for (FaceProfileEntity profile : eligible) {
                String prevStatus = profile.getStatus();
                Instant now = Instant.now();
                profile.setEncryptedEmbedding(null);
                profile.setStatus("PURGED");
                profile.setUpdatedAt(now);
                faceProfileRepository.save(profile);
                purgedCount++;

                auditService.record(
                        "FACE_PROFILE_RETENTION_PURGED",
                        "FACE_PROFILE",
                        profile.getId().toString(),
                        "Xóa vector khuôn mặt hết hạn hoặc đã thu hồi đồng ý (" + trigger + ")",
                        Map.of("status", prevStatus, "hadEmbedding", true),
                        Map.of("status", "PURGED", "hadEmbedding", false)
                );
            }

            job.setFinishedAt(Instant.now());
            job.setStatus("SUCCESS");
            job.setProcessedCount(purgedCount);
            job.setSummaryJson(writeJson(Map.of("trigger", trigger, "purgedFaceProfiles", purgedCount)));
            jobLogRepository.save(job);
            log.info("Face profile retention job completed [trigger={}, purged={}]", trigger, purgedCount);
            return purgedCount;
        } catch (Exception ex) {
            job.setFinishedAt(Instant.now());
            job.setStatus("FAILED");
            job.setProcessedCount(purgedCount);
            job.setErrorCode(ex.getClass().getSimpleName());
            jobLogRepository.save(job);
            log.error("Face profile retention job failed: {}", ex.getMessage());
            throw ex;
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            return "{}";
        }
    }
}

