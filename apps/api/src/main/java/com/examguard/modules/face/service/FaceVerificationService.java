package com.examguard.modules.face.service;

import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.common.web.TraceIdFilter;
import com.examguard.config.BiometricProperties;
import com.examguard.modules.attempts.entity.ExamAttemptEntity;
import com.examguard.modules.attempts.repository.ExamAttemptRepository;
import com.examguard.modules.attempts.service.AttemptCommandService;
import com.examguard.modules.control.service.TeacherControlService;
import com.examguard.modules.face.client.AiFaceClient;
import com.examguard.modules.face.client.AiFaceClient.*;
import com.examguard.modules.face.dto.FaceDtos.*;
import com.examguard.modules.face.entity.*;
import com.examguard.modules.face.repository.*;
import com.examguard.modules.incidents.service.IncidentService;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.SecurityUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;

@Service
public class FaceVerificationService {

    private static final Logger log = LoggerFactory.getLogger(FaceVerificationService.class);

    private static final List<String> CHALLENGE_TYPES = List.of("BLINK", "TURN_LEFT", "TURN_RIGHT");
    private static final Set<String> CHECK_IN_STATES = Set.of("AUTHENTICATING", "REQUIRES_REVIEW");
    private static final Set<String> FAILED_DECISIONS = Set.of("NOT_VERIFIED", "RETRY_REQUIRED");

    private final SecureRandom secureRandom = new SecureRandom();
    private final FaceProfileRepository profileRepository;
    private final ModelRegistryRepository modelRegistryRepository;
    private final FaceVerificationLogRepository verificationLogRepository;
    private final LivenessLogRepository livenessLogRepository;
    private final AiInferenceLogRepository aiInferenceLogRepository;
    private final ExamAttemptRepository attemptRepository;
    private final AttemptCommandService attemptCommandService;
    private final TeacherControlService teacherControlService;
    private final IncidentService incidentService;
    private final AiFaceClient aiFaceClient;
    private final BiometricCryptoService cryptoService;
    private final FaceSettingsReader settingsReader;
    private final BiometricProperties biometricProperties;
    private final TransactionTemplate requiresNewTx;
    private final ObjectMapper objectMapper;

    public FaceVerificationService(
            FaceProfileRepository profileRepository,
            ModelRegistryRepository modelRegistryRepository,
            FaceVerificationLogRepository verificationLogRepository,
            LivenessLogRepository livenessLogRepository,
            AiInferenceLogRepository aiInferenceLogRepository,
            ExamAttemptRepository attemptRepository,
            AttemptCommandService attemptCommandService,
            TeacherControlService teacherControlService,
            IncidentService incidentService,
            AiFaceClient aiFaceClient,
            BiometricCryptoService cryptoService,
            FaceSettingsReader settingsReader,
            BiometricProperties biometricProperties,
            PlatformTransactionManager txManager,
            ObjectMapper objectMapper
    ) {
        this.profileRepository = profileRepository;
        this.modelRegistryRepository = modelRegistryRepository;
        this.verificationLogRepository = verificationLogRepository;
        this.livenessLogRepository = livenessLogRepository;
        this.aiInferenceLogRepository = aiInferenceLogRepository;
        this.attemptRepository = attemptRepository;
        this.attemptCommandService = attemptCommandService;
        this.teacherControlService = teacherControlService;
        this.incidentService = incidentService;
        this.aiFaceClient = aiFaceClient;
        this.cryptoService = cryptoService;
        this.settingsReader = settingsReader;
        this.biometricProperties = biometricProperties;
        this.objectMapper = objectMapper;
        this.requiresNewTx = new TransactionTemplate(txManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional
    public FaceChallengeResponse createChallenge(CreateChallengeRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        ExamAttemptEntity attempt = attemptRepository.findById(req.attemptId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
        if (!attempt.getStudentId().equals(actor.userId())) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "Cannot request verification challenge for another student");
        }
        boolean reverifying = attempt.getReverifyRequestedAt() != null
                && AttemptCommandService.IN_EXAM_STATES.contains(attempt.getStatus());
        if (!reverifying && !CHECK_IN_STATES.contains(attempt.getStatus())) {
            throw new AppException(ErrorCode.INVALID_STATE_TRANSITION,
                    "Attempt is not in a verifiable state: " + attempt.getStatus());
        }

        FaceProfileEntity profile = profileRepository.findByUserId(actor.userId())
                .filter(p -> "ACTIVE".equals(p.getStatus()) && p.getEncryptedEmbedding() != null)
                .orElseThrow(() -> {
                    if (reverifying) {
                        requiresNewTx.executeWithoutResult(status -> escalateReverification(attempt,
                                "Thí sinh chưa có khuôn mặt mẫu — cần kiểm tra trực tiếp",
                                "Không thể đối chiếu tự động vì thí sinh chưa đăng ký khuôn mặt mẫu."));
                    }
                    return new AppException(ErrorCode.FACE_PROFILE_REQUIRED, "Active face profile required");
                });

        String challengeType = CHALLENGE_TYPES.get(secureRandom.nextInt(CHALLENGE_TYPES.size()));
        String nonce = generateNonce();
        Instant now = Instant.now();
        int ttl = Math.max(15, biometricProperties.challengeTtlSeconds());
        Instant expiresAt = now.plusSeconds(ttl);

        LivenessLogEntity liveness = new LivenessLogEntity();
        liveness.setId(UUID.randomUUID());
        liveness.setAttemptId(attempt.getId());
        liveness.setUserId(profile.getUserId());
        liveness.setChallengeNonce(nonce);
        liveness.setChallengeType(challengeType);
        liveness.setChallengeExpiresAt(expiresAt);
        liveness.setCreatedAt(now);
        livenessLogRepository.save(liveness);

        return new FaceChallengeResponse(
                liveness.getId(),
                attempt.getId(),
                nonce,
                challengeType,
                instructionFor(challengeType),
                expiresAt,
                6
        );
    }

    /**
     * Verifies Active Liveness + Face Similarity against AES-256-GCM encrypted stored embedding.
     * Deliberately NOT @Transactional on the outer method so external HTTP call to ai-service
     * never holds a database connection open and atomic nonce consumption commits immediately.
     */
    public VerifyFaceResponse verify(VerifyFaceRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        Instant now = Instant.now();
        String traceId = currentTraceId();

        // 1. Atomically consume the one-time challenge nonce (anti-replay + expiry + owner check)
        LivenessLogEntity challenge = requiresNewTx.execute(status -> {
            int updated = livenessLogRepository.consumeChallengeAtomically(
                    req.challengeId(), req.nonce().trim(), actor.userId(), req.attemptId(), now);
            if (updated != 1) {
                throw new AppException(ErrorCode.CHALLENGE_INVALID_OR_EXPIRED,
                        "Verification challenge is invalid, expired, or already used");
            }
            return livenessLogRepository.findById(req.challengeId())
                    .orElseThrow(() -> new AppException(ErrorCode.CHALLENGE_INVALID_OR_EXPIRED, "Challenge not found"));
        });

        // 2. Load active face profile (ciphertext only; decrypted briefly in RAM below)
        FaceProfileEntity profile = profileRepository.findByUserId(actor.userId())
                .filter(p -> "ACTIVE".equals(p.getStatus()) && p.getEncryptedEmbedding() != null)
                .orElseThrow(() -> new AppException(ErrorCode.FACE_PROFILE_REQUIRED, "Active face profile required"));

        ModelRegistryEntity defaultModel = modelRegistryRepository
                .findFirstByTaskTypeAndActiveTrueOrderByRegisteredAtDesc("FACE_EMBEDDING")
                .orElse(null);
        BigDecimal threshold = settingsReader.getSimilarityThreshold(
                defaultModel != null ? defaultModel.getDefaultThreshold() : null);
        int maxRetries = Math.max(1, biometricProperties.maxVerifyRetries());

        // 3. Call AI service with configured timeout (8s). Resilience: failure -> SERVICE_UNAVAILABLE + MANUAL_REVIEW fallback
        long startNs = System.nanoTime();
        AiVerifyLivenessResponse answer;
        try {
            answer = aiFaceClient.verifyLiveness(challenge.getChallengeType(), req.framesBase64());
        } catch (AiPayloadTooLargeException ex) {
            int ms = elapsedMs(startNs);
            recordInferenceLog(traceId, "VERIFY_LIVENESS", null, null, "PAYLOAD_TOO_LARGE", 413, ms, "FILE_TOO_LARGE");
            throw new AppException(ErrorCode.FILE_TOO_LARGE, "Verification frames payload exceeds 8MB limit");
        } catch (AiServiceUnavailableException ex) {
            int ms = elapsedMs(startNs);
            log.warn("Face verification AI fallback [attemptId={}, traceId={}, err={}]",
                    req.attemptId(), traceId, ex.getErrorCode());
            if (!ex.isUnreadableImage()) {
                return persistUnavailableOutcome(req, challenge, actor.userId(), defaultModel, threshold, ms, traceId, ex);
            }
            // Not an outage: it counts as a failed try, so sending rubbish does not end a pending check.
            answer = AiVerifyLivenessResponse.unreadable(ms);
        }
        final AiVerifyLivenessResponse aiResp = answer;

        int latencyMs = aiResp.latencyMs() > 0 ? aiResp.latencyMs() : elapsedMs(startNs);
        ModelRegistryEntity usedModel = resolveModelRegistry(aiResp.modelName(), aiResp.modelVersion(), defaultModel);

        // 4. Evaluate AI quality / liveness / cosine similarity in RAM
        String decision;
        String reasonCode = null;
        BigDecimal similarityScore = null;
        BigDecimal livenessScore = BigDecimal.valueOf(aiResp.livenessScore()).setScale(4, RoundingMode.HALF_UP);

        if (!"OK".equals(aiResp.status()) || !aiResp.livenessPassed() || aiResp.embedding() == null || aiResp.embedding().length == 0) {
            reasonCode = mapAiStatusToReasonCode(aiResp.status());
            decision = "RETRY_REQUIRED";
        } else {
            float[] liveEmbedding = aiResp.embedding();
            float[] storedEmbedding = null;
            try {
                storedEmbedding = cryptoService.decrypt(profile.getEncryptedEmbedding(), profile.getEncryptionKeyVersion());
                double sim = cryptoService.cosineSimilarity(storedEmbedding, liveEmbedding);
                similarityScore = BigDecimal.valueOf(sim).setScale(4, RoundingMode.HALF_UP);
                if (similarityScore.compareTo(threshold) >= 0) {
                    decision = "VERIFIED";
                } else {
                    decision = "NOT_VERIFIED";
                    reasonCode = "FACE_NOT_MATCHED";
                }
            } finally {
                Arrays.fill(liveEmbedding, 0.0f);
                if (storedEmbedding != null) {
                    Arrays.fill(storedEmbedding, 0.0f);
                }
            }
        }

        // 5. Persist logs, enforce max retry -> MANUAL_REVIEW escalation, and transition Attempt state
        final String initialDecision = decision;
        final String finalReasonCode = reasonCode;
        final BigDecimal finalSimilarity = similarityScore;

        return requiresNewTx.execute(status -> {
            recordInferenceLog(traceId, "VERIFY_LIVENESS", aiResp.modelName(), aiResp.modelVersion(),
                    aiResp.status(), 200, latencyMs, "OK".equals(aiResp.status()) ? null : aiResp.status());

            ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(req.attemptId())
                    .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
            boolean midExam = attempt.getStartedAt() != null;
            long priorFailures = midExam
                    ? verificationLogRepository.countByAttemptIdAndPhaseAndDecisionInAndCreatedAtGreaterThanEqual(
                            req.attemptId(), "REVERIFY", FAILED_DECISIONS, reverifyWindowStart(attempt, challenge))
                    : verificationLogRepository.countByAttemptIdAndPhaseAndDecisionIn(
                            req.attemptId(), "PRE_EXAM", FAILED_DECISIONS);

            String effectiveDecision = initialDecision;
            boolean fallbackManual = false;
            int remainingRetries;

            if ("VERIFIED".equals(initialDecision)) {
                remainingRetries = Math.max(0, maxRetries - (int) priorFailures);
            } else {
                long totalFailures = priorFailures + 1;
                if (totalFailures >= maxRetries) {
                    effectiveDecision = "MANUAL_REVIEW";
                    fallbackManual = true;
                    remainingRetries = 0;
                } else {
                    remainingRetries = (int) (maxRetries - totalFailures);
                }
            }

            FaceVerificationLogEntity vlog = new FaceVerificationLogEntity();
            vlog.setId(UUID.randomUUID());
            vlog.setAttemptId(req.attemptId());
            vlog.setUserId(actor.userId());
            vlog.setPhase(midExam ? "REVERIFY" : "PRE_EXAM");
            vlog.setModelRegistryId(usedModel != null ? usedModel.getId() : null);
            vlog.setSimilarityScore(finalSimilarity);
            vlog.setThresholdUsed(threshold);
            vlog.setDecision(effectiveDecision);
            vlog.setQualityJson(writeJson(aiResp.quality()));
            vlog.setLatencyMs(latencyMs);
            vlog.setTraceId(traceId);
            vlog.setCreatedAt(Instant.now());
            verificationLogRepository.save(vlog);

            LivenessLogEntity livenessEntity = livenessLogRepository.findById(challenge.getId()).orElseThrow();
            livenessEntity.setVerificationLogId(vlog.getId());
            livenessEntity.setPassed(aiResp.livenessPassed());
            livenessEntity.setLivenessScore(livenessScore);
            livenessEntity.setFrameCount(req.framesBase64().size());
            livenessEntity.setLatencyMs(latencyMs);
            livenessLogRepository.save(livenessEntity);

            String attemptStatus;
            if (midExam) {
                // A mid-exam check never changes the attempt itself; it only informs the teacher.
                attemptStatus = attempt.getStatus();
                if ("VERIFIED".equals(effectiveDecision)) {
                    teacherControlService.completeReverification(req.attemptId(), effectiveDecision);
                } else if ("MANUAL_REVIEW".equals(effectiveDecision)) {
                    escalateReverification(attempt,
                            "Xác thực lại khuôn mặt giữa giờ không thành công — cần kiểm tra trực tiếp",
                            "Thí sinh đã thử " + maxRetries + " lần nhưng chưa khớp. Bài thi vẫn tiếp tục chờ giám thị xác nhận.");
                }
            } else if ("VERIFIED".equals(effectiveDecision)) {
                attemptStatus = attemptCommandService.markReadyByFaceVerification(req.attemptId());
            } else if ("MANUAL_REVIEW".equals(effectiveDecision)) {
                attemptStatus = attemptCommandService.markRequiresReviewFromAuth(req.attemptId(),
                        "Quá số lần thử xác thực khuôn mặt (" + maxRetries + ")");
                attemptRepository.findById(req.attemptId()).ifPresent(att ->
                        incidentService.openSystemIncident(
                                att.getSessionId(), att.getId(), actor.userId(),
                                "FACE_REPEATED_MISMATCH", "HIGH",
                                "Xác thực khuôn mặt thất bại nhiều lần — cần duyệt thủ công",
                                "Thí sinh vượt quá giới hạn thử xác thực khuôn mặt (" + maxRetries + " lần).",
                                actor.userId()
                        ));
            } else {
                attemptStatus = attemptRepository.findById(req.attemptId())
                        .map(ExamAttemptEntity::getStatus)
                        .orElse("AUTHENTICATING");
            }

            return new VerifyFaceResponse(
                    vlog.getId(),
                    req.attemptId(),
                    attemptStatus,
                    effectiveDecision,
                    finalReasonCode,
                    aiResp.livenessPassed(),
                    livenessScore,
                    finalSimilarity,
                    threshold,
                    remainingRetries,
                    fallbackManual,
                    latencyMs,
                    toQualityView(aiResp.quality())
            );
        });
    }

    private VerifyFaceResponse persistUnavailableOutcome(
            VerifyFaceRequest req,
            LivenessLogEntity challenge,
            UUID userId,
            ModelRegistryEntity defaultModel,
            BigDecimal threshold,
            int latencyMs,
            String traceId,
            AiServiceUnavailableException ex
    ) {
        return requiresNewTx.execute(status -> {
            ExamAttemptEntity attempt = attemptRepository.findByIdForUpdate(req.attemptId())
                    .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Attempt not found"));
            boolean midExam = attempt.getStartedAt() != null;
            recordInferenceLog(traceId, "VERIFY_LIVENESS",
                    defaultModel != null ? defaultModel.getModelName() : null,
                    defaultModel != null ? defaultModel.getModelVersion() : null,
                    "SERVICE_UNAVAILABLE", ex.getHttpStatus(), latencyMs, ex.getErrorCode());

            FaceVerificationLogEntity vlog = new FaceVerificationLogEntity();
            vlog.setId(UUID.randomUUID());
            vlog.setAttemptId(req.attemptId());
            vlog.setUserId(userId);
            vlog.setPhase(midExam ? "REVERIFY" : "PRE_EXAM");
            vlog.setModelRegistryId(defaultModel != null ? defaultModel.getId() : null);
            vlog.setThresholdUsed(threshold);
            vlog.setDecision("SERVICE_UNAVAILABLE");
            vlog.setLatencyMs(latencyMs);
            vlog.setTraceId(traceId);
            vlog.setCreatedAt(Instant.now());
            verificationLogRepository.save(vlog);

            LivenessLogEntity livenessEntity = livenessLogRepository.findById(challenge.getId()).orElseThrow();
            livenessEntity.setVerificationLogId(vlog.getId());
            livenessEntity.setPassed(null);
            livenessEntity.setFrameCount(req.framesBase64().size());
            livenessEntity.setLatencyMs(latencyMs);
            livenessLogRepository.save(livenessEntity);

            // Never flag cheating on AI outage: route calmly to MANUAL_REVIEW per §3 #5 & §8
            String attemptStatus = midExam
                    ? attempt.getStatus()
                    : attemptCommandService.markRequiresReviewFromAuth(
                            req.attemptId(), "Dịch vụ xác thực khuôn mặt tạm gián đoạn — chuyển giám thị xác nhận");
            incidentService.openSystemIncident(
                    attempt.getSessionId(), attempt.getId(), userId,
                    "AI_SERVICE_UNAVAILABLE", "MEDIUM",
                    "Dịch vụ AI xác thực khuôn mặt tạm gián đoạn",
                    "Hệ thống chuyển thí sinh sang xác nhận thủ công để tránh gián đoạn làm bài.",
                    userId
            );
            if (midExam) {
                teacherControlService.completeReverification(req.attemptId(), "SERVICE_UNAVAILABLE");
            }

            return new VerifyFaceResponse(
                    vlog.getId(),
                    req.attemptId(),
                    attemptStatus,
                    "SERVICE_UNAVAILABLE",
                    "AI_SERVICE_UNAVAILABLE",
                    null,
                    null,
                    null,
                    threshold,
                    0,
                    true,
                    latencyMs,
                    null
            );
        });
    }

    /** Hands a mid-exam check the AI could not settle over to a human. */
    private void escalateReverification(ExamAttemptEntity attempt, String summary, String description) {
        incidentService.openSystemIncident(
                attempt.getSessionId(), attempt.getId(), attempt.getStudentId(),
                "FACE_REPEATED_MISMATCH", "HIGH", summary, description, attempt.getStudentId());
        teacherControlService.completeReverification(attempt.getId(), "MANUAL_REVIEW");
    }

    /** Failures before the current request must not use up the student's retries. */
    private static Instant reverifyWindowStart(ExamAttemptEntity attempt, LivenessLogEntity challenge) {
        return attempt.getReverifyRequestedAt() != null ? attempt.getReverifyRequestedAt() : challenge.getCreatedAt();
    }

    private ModelRegistryEntity resolveModelRegistry(String name, String ver, ModelRegistryEntity fallback) {
        if (name != null && ver != null) {
            Optional<ModelRegistryEntity> exact = modelRegistryRepository.findByModelNameAndModelVersion(name, ver);
            if (exact.isPresent()) return exact.get();
        }
        return fallback;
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

    private String generateNonce() {
        byte[] bytes = new byte[24];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String instructionFor(String challengeType) {
        return switch (challengeType) {
            case "BLINK" -> "Nhìn thẳng camera và chớp mắt 2 lần chậm rãi.";
            case "TURN_LEFT" -> "Quay nhẹ đầu sang trái rồi nhìn thẳng lại.";
            case "TURN_RIGHT" -> "Quay nhẹ đầu sang phải rồi nhìn thẳng lại.";
            default -> "Nhìn thẳng vào camera và làm theo hướng dẫn.";
        };
    }

    private static String mapAiStatusToReasonCode(String aiStatus) {
        return switch (String.valueOf(aiStatus)) {
            case "NO_FACE" -> "FACE_NOT_DETECTED";
            case "MULTIPLE_FACES" -> "FACE_MULTIPLE_DETECTED";
            case "LOW_QUALITY" -> "FACE_LOW_QUALITY";
            default -> "LIVENESS_FAILED";
        };
    }

    private static FaceQualityView toQualityView(AiQualityMetrics q) {
        if (q == null) return null;
        return new FaceQualityView(q.blur(), q.brightness(), q.faceSizeRatio(), q.passed(), q.reasonCode());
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
