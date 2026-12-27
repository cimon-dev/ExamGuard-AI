package com.examguard.modules.proctoring.service;

import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.common.storage.MinioStorageService;
import com.examguard.config.EvidenceProperties;
import com.examguard.modules.audit.service.AuditService;
import com.examguard.modules.face.service.FaceSettingsReader;
import com.examguard.modules.proctoring.dto.ProctoringDtos.EvidenceAccessUrlResponse;
import com.examguard.modules.proctoring.entity.EvidenceAssetEntity;
import com.examguard.modules.proctoring.repository.EvidenceAssetRepository;
import com.examguard.modules.sessions.repository.ExamSessionProctorRepository;
import com.examguard.modules.sessions.repository.ExamSessionRepository;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Private Evidence Storage per ADR-01:
 * Stores JPEG snapshots in private internal MinIO bucket with SHA-256 + retention policy,
 * and serves them exclusively through 60-second HMAC-SHA256 signed URLs with RBAC + scope checks + audit.
 */
@Service
public class EvidenceService {

    private static final Logger log = LoggerFactory.getLogger(EvidenceService.class);

    private final EvidenceAssetRepository evidenceRepository;
    private final MinioStorageService storageService;
    private final EvidenceProperties evidenceProperties;
    private final FaceSettingsReader settingsReader;
    private final ExamSessionProctorRepository sessionProctorRepository;
    private final ExamSessionRepository sessionRepository;
    private final AuditService auditService;

    public EvidenceService(
            EvidenceAssetRepository evidenceRepository,
            MinioStorageService storageService,
            EvidenceProperties evidenceProperties,
            FaceSettingsReader settingsReader,
            ExamSessionProctorRepository sessionProctorRepository,
            ExamSessionRepository sessionRepository,
            AuditService auditService
    ) {
        this.evidenceRepository = evidenceRepository;
        this.storageService = storageService;
        this.evidenceProperties = evidenceProperties;
        this.settingsReader = settingsReader;
        this.sessionProctorRepository = sessionProctorRepository;
        this.sessionRepository = sessionRepository;
        this.auditService = auditService;
    }

    @Transactional
    public EvidenceAssetEntity storeBase64Snapshot(
            UUID attemptId,
            UUID sessionId,
            String assetType,
            String imageBase64
    ) {
        if (imageBase64 == null || imageBase64.isBlank()) {
            return null;
        }
        try {
            String raw = imageBase64.contains(",") ? imageBase64.substring(imageBase64.indexOf(',') + 1) : imageBase64;
            byte[] bytes = Base64.getDecoder().decode(raw.trim());
            String mime = detectMime(bytes);
            storageService.validateImageBytes(bytes, mime);

            UUID assetId = UUID.randomUUID();
            String ext = "image/png".equals(mime) ? "png" : ("image/webp".equals(mime) ? "webp" : "jpg");
            String bucket = storageService.getEvidenceBucket();
            String objectKey = "evidence/" + sessionId + "/" + attemptId + "/" + assetId + "." + ext;

            storageService.putPrivateObject(bucket, objectKey, bytes, mime);

            Instant now = Instant.now();
            int retentionDays = settingsReader.getEvidenceRetentionDays();

            EvidenceAssetEntity asset = new EvidenceAssetEntity();
            asset.setId(assetId);
            asset.setAttemptId(attemptId);
            asset.setSessionId(sessionId);
            asset.setAssetType(assetType);
            asset.setStorageBucket(bucket);
            asset.setObjectKey(objectKey);
            asset.setMimeType(mime);
            asset.setSizeBytes(bytes.length);
            asset.setSha256Hash(sha256Hex(bytes));
            asset.setStatus("ACTIVE");
            asset.setRetentionExpiresAt(now.plus(retentionDays, ChronoUnit.DAYS));
            asset.setCreatedAt(now);
            return evidenceRepository.save(asset);
        } catch (Exception ex) {
            log.warn("Failed to persist proctoring evidence snapshot [attemptId={}]: {}", attemptId, ex.getClass().getSimpleName());
            return null;
        }
    }

    @Transactional
    public EvidenceAccessUrlResponse generateSignedAccessUrl(UUID evidenceId) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        EvidenceAssetEntity asset = evidenceRepository.findById(evidenceId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Evidence asset not found"));

        enforceSessionMonitorScope(actor, asset.getSessionId());

        Instant now = Instant.now();
        if (!"ACTIVE".equals(asset.getStatus()) || now.isAfter(asset.getRetentionExpiresAt())) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Evidence asset is purged or expired");
        }

        long ttlSeconds = Math.max(10L, Math.min(300L, evidenceProperties.urlTtlSeconds()));
        Instant expiresAt = now.plusSeconds(ttlSeconds);
        long expEpoch = expiresAt.getEpochSecond();
        String sig = sign(asset.getId(), actor.userId(), expEpoch);

        String url = "/api/v1/evidence/" + asset.getId()
                + "/content?exp=" + expEpoch
                + "&uid=" + actor.userId()
                + "&sig=" + sig;

        auditService.record(
                "EVIDENCE_ACCESS_GRANTED",
                "EVIDENCE_ASSET",
                asset.getId().toString(),
                "Cấp liên kết xem bằng chứng giám sát ngắn hạn (" + ttlSeconds + "s)",
                null,
                Map.of("sessionId", asset.getSessionId().toString(), "attemptId", asset.getAttemptId().toString(), "expiresAt", expiresAt.toString())
        );

        return new EvidenceAccessUrlResponse(asset.getId(), url, expiresAt, asset.getMimeType());
    }

    @Transactional(readOnly = true)
    public EvidencePayload streamSignedContent(UUID evidenceId, long expEpoch, UUID uid, String sig) {
        if (uid == null || sig == null || sig.isBlank()) {
            throw new AppException(ErrorCode.EVIDENCE_LINK_EXPIRED, "Missing evidence signature parameters");
        }
        long nowEpoch = Instant.now().getEpochSecond();
        if (nowEpoch > expEpoch) {
            throw new AppException(ErrorCode.EVIDENCE_LINK_EXPIRED, "Signed evidence link has expired");
        }
        String expectedSig = sign(evidenceId, uid, expEpoch);
        boolean valid = MessageDigest.isEqual(
                expectedSig.getBytes(StandardCharsets.UTF_8),
                sig.trim().getBytes(StandardCharsets.UTF_8)
        );
        if (!valid) {
            throw new AppException(ErrorCode.EVIDENCE_LINK_EXPIRED, "Invalid evidence signature");
        }

        EvidenceAssetEntity asset = evidenceRepository.findById(evidenceId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Evidence asset not found"));
        if (!"ACTIVE".equals(asset.getStatus())) {
            throw new AppException(ErrorCode.RESOURCE_NOT_FOUND, "Evidence asset has been purged");
        }

        byte[] content = storageService.getObjectBytes(asset.getStorageBucket(), asset.getObjectKey());
        return new EvidencePayload(content, asset.getMimeType());
    }

    public void enforceSessionMonitorScope(ExamGuardPrincipal actor, UUID sessionId) {
        if (actor.hasRole("ADMIN")) {
            return;
        }
        boolean hasPerm = actor.hasPermission("PROCTORING_READ") || actor.hasPermission("PROCTORING_REVIEW");
        if (!hasPerm) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "Missing proctoring permission");
        }
        boolean assigned = sessionProctorRepository.existsBySessionIdAndUserId(sessionId, actor.userId())
                || sessionRepository.findById(sessionId).map(s -> s.getCreatedBy().equals(actor.userId())).orElse(false);
        if (!assigned) {
            throw new AppException(ErrorCode.ACCESS_DENIED, "Not assigned to monitor this exam session");
        }
    }

    private String sign(UUID evidenceId, UUID actorId, long expEpoch) {
        try {
            String payload = evidenceId + "|" + actorId + "|" + expEpoch;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(evidenceProperties.signingSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("HMAC signing failed", ex);
        }
    }

    private static String sha256Hex(byte[] bytes) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] hash = md.digest(bytes);
        StringBuilder sb = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static String detectMime(byte[] b) {
        if (b.length >= 4 && (b[0] & 0xFF) == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47) {
            return "image/png";
        }
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return "image/webp";
        }
        return "image/jpeg";
    }

    public record EvidencePayload(byte[] bytes, String mimeType) {}
}
