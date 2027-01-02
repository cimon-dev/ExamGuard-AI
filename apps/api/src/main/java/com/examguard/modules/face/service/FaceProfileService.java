package com.examguard.modules.face.service;

import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.common.web.TraceIdFilter;
import com.examguard.config.BiometricProperties;
import com.examguard.modules.attempts.repository.ExamAttemptRepository;
import com.examguard.modules.audit.service.AuditService;
import com.examguard.modules.face.client.AiFaceClient;
import com.examguard.modules.face.client.AiFaceClient.*;
import com.examguard.modules.face.dto.FaceDtos.*;
import com.examguard.modules.face.entity.*;
import com.examguard.modules.face.repository.*;
import com.examguard.modules.sessions.service.SessionAccessGuard;
import com.examguard.modules.users.repository.UserRepository;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.SecurityUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class FaceProfileService {

    private final FaceProfileRepository profileRepository;
    private final FaceProfileVersionRepository versionRepository;
    private final ModelRegistryRepository modelRegistryRepository;
    private final FaceVerificationLogRepository verificationLogRepository;
    private final AiInferenceLogRepository aiInferenceLogRepository;
    private final UserRepository userRepository;
    private final ExamAttemptRepository attemptRepository;
    private final SessionAccessGuard sessionAccessGuard;
    private final AiFaceClient aiFaceClient;
    private final BiometricCryptoService cryptoService;
    private final FaceSettingsReader settingsReader;
    private final BiometricProperties biometricProperties;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate txTemplate;

    public FaceProfileService(
            FaceProfileRepository profileRepository,
            FaceProfileVersionRepository versionRepository,
            ModelRegistryRepository modelRegistryRepository,
            FaceVerificationLogRepository verificationLogRepository,
            AiInferenceLogRepository aiInferenceLogRepository,
            UserRepository userRepository,
            ExamAttemptRepository attemptRepository,
            SessionAccessGuard sessionAccessGuard,
            AiFaceClient aiFaceClient,
            BiometricCryptoService cryptoService,
            FaceSettingsReader settingsReader,
            BiometricProperties biometricProperties,
            AuditService auditService,
            ObjectMapper objectMapper,
            PlatformTransactionManager txManager
    ) {
        this.profileRepository = profileRepository;
        this.versionRepository = versionRepository;
        this.modelRegistryRepository = modelRegistryRepository;
        this.verificationLogRepository = verificationLogRepository;
        this.aiInferenceLogRepository = aiInferenceLogRepository;
        this.userRepository = userRepository;
        this.attemptRepository = attemptRepository;
        this.sessionAccessGuard = sessionAccessGuard;
        this.aiFaceClient = aiFaceClient;
        this.cryptoService = cryptoService;
        this.settingsReader = settingsReader;
        this.biometricProperties = biometricProperties;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
        this.txTemplate = new TransactionTemplate(txManager);
        this.txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    }

    @Transactional(readOnly = true)
    public FaceProfileResponse getMyProfile() {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        return getProfileResponseForUser(actor.userId());
    }

    @Transactional(readOnly = true)
    public FaceProfileResponse getProfileForUser(UUID userId) {
        if (!userRepository.existsById(userId)) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "User not found");
        }
        sessionAccessGuard.enforceViewStudent(SecurityUtils.requirePrincipal(), userId);
        return getProfileResponseForUser(userId);
    }

    public FaceProfileResponse enrollMyFace(EnrollFaceRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        if (!req.consentAccepted()) {
            throw new AppException(ErrorCode.FACE_CONSENT_REQUIRED, "Biometric consent is mandatory before enrollment");
        }
        // Otherwise whoever is sitting there could enroll their own face and then pass re-verification.
        if (attemptRepository.isSittingAnExam(actor.userId(), Instant.now().minus(1, ChronoUnit.DAYS))) {
            throw new AppException(ErrorCode.FACE_PROFILE_LOCKED_DURING_EXAM, "Face profile cannot change during an exam");
        }

        String traceId = currentTraceId();
        long startNs = System.nanoTime();
        AiEnrollExtractResponse aiResp;
        try {
            aiResp = aiFaceClient.enrollExtract(req.imageBase64());
        } catch (AiPayloadTooLargeException ex) {
            recordInferenceLog(traceId, "ENROLL_EXTRACT", null, null, "PAYLOAD_TOO_LARGE", 413, elapsedMs(startNs), "FILE_TOO_LARGE");
            throw new AppException(ErrorCode.FILE_TOO_LARGE, "Image payload too large");
        } catch (AiServiceUnavailableException ex) {
            if (ex.getHttpStatus() == 400) {
                // The AI service works, but the uploaded file is not a readable image.
                recordInferenceLog(traceId, "ENROLL_EXTRACT", null, null, "INVALID_IMAGE", 400, elapsedMs(startNs), "INVALID_FILE_TYPE");
                throw new AppException(ErrorCode.INVALID_FILE_TYPE, "Enrollment image cannot be decoded");
            }
            recordInferenceLog(traceId, "ENROLL_EXTRACT", null, null, "SERVICE_UNAVAILABLE", ex.getHttpStatus(), elapsedMs(startNs), ex.getErrorCode());
            recordEnrollVerificationLog(actor.userId(), null, "SERVICE_UNAVAILABLE", null, elapsedMs(startNs), traceId);
            throw new AppException(ErrorCode.AI_SERVICE_UNAVAILABLE, "AI face service is unavailable");
        }

        int latencyMs = aiResp.latencyMs() > 0 ? aiResp.latencyMs() : elapsedMs(startNs);
        recordInferenceLog(traceId, "ENROLL_EXTRACT", aiResp.modelName(), aiResp.modelVersion(), aiResp.status(), 200, latencyMs,
                "OK".equals(aiResp.status()) ? null : aiResp.status());

        ModelRegistryEntity model = resolveModelRegistry(aiResp.modelName(), aiResp.modelVersion());

        if (!"OK".equals(aiResp.status()) || aiResp.embedding() == null || aiResp.embedding().length == 0) {
            recordEnrollVerificationLog(actor.userId(), model != null ? model.getId() : null, "RETRY_REQUIRED",
                    aiResp.quality(), latencyMs, traceId);
            throw switch (String.valueOf(aiResp.status())) {
                case "NO_FACE" -> new AppException(ErrorCode.FACE_NOT_DETECTED, "No face detected during enrollment");
                case "MULTIPLE_FACES" -> new AppException(ErrorCode.FACE_MULTIPLE_DETECTED, "Multiple faces detected during enrollment");
                default -> new AppException(ErrorCode.FACE_LOW_QUALITY, "Low image quality or non-frontal pose during enrollment");
            };
        }

        float[] liveEmbedding = aiResp.embedding();
        BiometricCryptoService.EncryptedEmbedding encrypted;
        try {
            encrypted = cryptoService.encrypt(liveEmbedding);
        } finally {
            Arrays.fill(liveEmbedding, 0.0f);
        }

        BigDecimal qualityScore = computeNormalizedQualityScore(aiResp.quality());
        String consentVer = (req.consentVersion() != null && !req.consentVersion().isBlank())
                ? req.consentVersion().trim()
                : biometricProperties.consentVersion();

        return Objects.requireNonNull(txTemplate.execute(status ->
                persistEnrolledProfile(actor.userId(), consentVer, encrypted, model, qualityScore, aiResp.quality(), latencyMs, traceId, req.updateReason())));
    }

    private FaceProfileResponse persistEnrolledProfile(
            UUID userId,
            String consentVersion,
            BiometricCryptoService.EncryptedEmbedding encrypted,
            ModelRegistryEntity model,
            BigDecimal qualityScore,
            AiQualityMetrics quality,
            int latencyMs,
            String traceId,
            String updateReason
    ) {
        Instant now = Instant.now();
        int retentionDays = settingsReader.getFaceProfileRetentionDays();
        Instant retentionExpiresAt = now.plus(retentionDays, ChronoUnit.DAYS);

        Optional<FaceProfileEntity> existingOpt = profileRepository.findByUserId(userId);
        FaceProfileEntity profile;
        boolean isUpdate = false;
        String previousStatus = "NOT_ENROLLED";

        if (existingOpt.isPresent()) {
            profile = existingOpt.get();
            previousStatus = profile.getStatus();
            if ("ACTIVE".equals(profile.getStatus()) && profile.getEncryptedEmbedding() != null) {
                isUpdate = true;
                int nextVersionNo = (int) versionRepository.countByFaceProfileId(profile.getId()) + 1;
                FaceProfileVersionEntity archived = new FaceProfileVersionEntity();
                archived.setId(UUID.randomUUID());
                archived.setFaceProfileId(profile.getId());
                archived.setVersionNo(nextVersionNo);
                archived.setEncryptedEmbedding(profile.getEncryptedEmbedding());
                archived.setEncryptionKeyVersion(profile.getEncryptionKeyVersion());
                archived.setModelRegistryId(profile.getModelRegistryId());
                archived.setQualityScore(profile.getQualityScore());
                archived.setReplacedReason(updateReason != null && !updateReason.isBlank()
                        ? updateReason.trim()
                        : "Thí sinh cập nhật khuôn mặt mẫu");
                archived.setCreatedAt(now);
                versionRepository.save(archived);
            }
        } else {
            profile = new FaceProfileEntity();
            profile.setId(UUID.randomUUID());
            profile.setUserId(userId);
            profile.setCreatedAt(now);
        }

        profile.setConsentAccepted(true);
        profile.setConsentVersion(consentVersion);
        profile.setConsentedAt(now);
        profile.setEncryptedEmbedding(encrypted.ciphertext());
        profile.setEncryptionKeyVersion(encrypted.keyVersion());
        profile.setModelRegistryId(model != null ? model.getId() : null);
        profile.setQualityScore(qualityScore);
        profile.setStatus("ACTIVE");
        profile.setRetentionExpiresAt(retentionExpiresAt);
        profile.setUpdatedAt(now);
        profileRepository.save(profile);

        recordEnrollVerificationLog(userId, model != null ? model.getId() : null, "VERIFIED", quality, latencyMs, traceId);

        // Strictly zero biometric data in audit_logs!
        auditService.record(
                isUpdate ? "FACE_PROFILE_UPDATED" : "FACE_PROFILE_ENROLLED",
                "FACE_PROFILE",
                profile.getId().toString(),
                updateReason,
                Map.of("status", previousStatus),
                Map.of(
                        "status", "ACTIVE",
                        "consentVersion", consentVersion,
                        "encryptionKeyVersion", encrypted.keyVersion(),
                        "retentionExpiresAt", retentionExpiresAt.toString()
                )
        );

        return toResponse(profile, model);
    }

    @Transactional
    public FaceProfileResponse revokeAndPurgeMyProfile(String reason) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        return revokeAndPurgeInternal(actor.userId(), reason, "FACE_PROFILE_SELF_PURGED");
    }

    @Transactional
    public FaceProfileResponse adminRevokeAndPurgeProfile(UUID targetUserId, String reason) {
        if (!userRepository.existsById(targetUserId)) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "User not found");
        }
        return revokeAndPurgeInternal(targetUserId, reason, "FACE_PROFILE_ADMIN_PURGED");
    }

    private FaceProfileResponse revokeAndPurgeInternal(UUID userId, String reason, String auditAction) {
        FaceProfileEntity profile = profileRepository.findByUserId(userId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Face profile not found"));

        String prevStatus = profile.getStatus();
        Instant now = Instant.now();

        // Walk REVOKED -> PURGED and erase all encrypted_embedding ciphertexts from DB
        profile.setStatus("REVOKED");
        profile.setUpdatedAt(now);
        profileRepository.saveAndFlush(profile);

        versionRepository.purgeEmbeddingsByFaceProfileId(profile.getId());

        profile.setEncryptedEmbedding(null);
        profile.setStatus("PURGED");
        profile.setRetentionExpiresAt(now);
        profile.setUpdatedAt(now);
        profileRepository.save(profile);

        auditService.record(
                auditAction,
                "FACE_PROFILE",
                profile.getId().toString(),
                reason.trim(),
                Map.of("status", prevStatus, "hasCiphertext", !"PURGED".equals(prevStatus)),
                Map.of("status", "PURGED", "hasCiphertext", false, "purgedAt", now.toString())
        );

        ModelRegistryEntity model = profile.getModelRegistryId() != null
                ? modelRegistryRepository.findById(profile.getModelRegistryId()).orElse(null)
                : null;
        return toResponse(profile, model);
    }

    private FaceProfileResponse getProfileResponseForUser(UUID userId) {
        Optional<FaceProfileEntity> opt = profileRepository.findByUserId(userId);
        if (opt.isEmpty()) {
            return new FaceProfileResponse(false, "NOT_ENROLLED", false, null, null, null, null, null, null, 0L, null);
        }
        FaceProfileEntity profile = opt.get();
        ModelRegistryEntity model = profile.getModelRegistryId() != null
                ? modelRegistryRepository.findById(profile.getModelRegistryId()).orElse(null)
                : null;
        return toResponse(profile, model);
    }

    private FaceProfileResponse toResponse(FaceProfileEntity p, ModelRegistryEntity model) {
        long archivedVersions = versionRepository.countByFaceProfileId(p.getId());
        long totalVersions = "ACTIVE".equals(p.getStatus()) ? archivedVersions + 1 : archivedVersions;
        return new FaceProfileResponse(
                "ACTIVE".equals(p.getStatus()),
                p.getStatus(),
                p.isConsentAccepted(),
                p.getConsentVersion(),
                p.getConsentedAt(),
                model != null ? model.getModelName() : null,
                model != null ? model.getModelVersion() : null,
                p.getQualityScore(),
                p.getRetentionExpiresAt(),
                totalVersions,
                p.getUpdatedAt()
        );
    }

    private ModelRegistryEntity resolveModelRegistry(String modelName, String modelVersion) {
        if (modelName != null && modelVersion != null) {
            Optional<ModelRegistryEntity> exact = modelRegistryRepository.findByModelNameAndModelVersion(modelName, modelVersion);
            if (exact.isPresent()) return exact.get();
        }
        return modelRegistryRepository.findFirstByTaskTypeAndActiveTrueOrderByRegisteredAtDesc("FACE_EMBEDDING").orElse(null);
    }

    private void recordEnrollVerificationLog(
            UUID userId,
            UUID modelRegistryId,
            String decision,
            AiQualityMetrics quality,
            int latencyMs,
            String traceId
    ) {
        FaceVerificationLogEntity logEntity = new FaceVerificationLogEntity();
        logEntity.setId(UUID.randomUUID());
        logEntity.setAttemptId(null);
        logEntity.setUserId(userId);
        logEntity.setPhase("ENROLL");
        logEntity.setModelRegistryId(modelRegistryId);
        logEntity.setDecision(decision);
        logEntity.setQualityJson(writeJson(quality));
        logEntity.setLatencyMs(latencyMs);
        logEntity.setTraceId(traceId);
        logEntity.setCreatedAt(Instant.now());
        verificationLogRepository.save(logEntity);
    }

    private void recordInferenceLog(
            String traceId,
            String task,
            String modelName,
            String modelVersion,
            String status,
            int httpStatus,
            int latencyMs,
            String errorCode
    ) {
        AiInferenceLogEntity logEntity = new AiInferenceLogEntity();
        logEntity.setId(UUID.randomUUID());
        logEntity.setTraceId(traceId);
        logEntity.setTask(task);
        logEntity.setModelName(modelName);
        logEntity.setModelVersion(modelVersion);
        logEntity.setStatus(status);
        logEntity.setHttpStatus(httpStatus);
        logEntity.setLatencyMs(latencyMs);
        logEntity.setErrorCode(errorCode);
        logEntity.setCreatedAt(Instant.now());
        aiInferenceLogRepository.save(logEntity);
    }

    private BigDecimal computeNormalizedQualityScore(AiQualityMetrics q) {
        if (q == null) return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        double blurNorm = Math.min(1.0, Math.max(0.0, q.blur() / 200.0));
        double brightDist = Math.abs(q.brightness() - 128.0) / 128.0;
        double brightNorm = Math.max(0.0, 1.0 - brightDist);
        double ratioNorm = Math.min(1.0, Math.max(0.0, q.faceSizeRatio() / 0.15));
        double score = 0.45 * blurNorm + 0.30 * brightNorm + 0.25 * ratioNorm;
        return BigDecimal.valueOf(score).setScale(4, RoundingMode.HALF_UP);
    }

    private String writeJson(Object obj) {
        if (obj == null) return null;
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            return null;
        }
    }

    private static String currentTraceId() {
        String t = MDC.get(TraceIdFilter.MDC_KEY);
        return (t != null && !t.isBlank()) ? t : UUID.randomUUID().toString();
    }

    private static int elapsedMs(long startNs) {
        return (int) Math.max(1L, (System.nanoTime() - startNs) / 1_000_000L);
    }
}
