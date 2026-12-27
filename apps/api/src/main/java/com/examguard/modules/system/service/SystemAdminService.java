package com.examguard.modules.system.service;

import com.examguard.common.error.AppException;
import com.examguard.common.error.ErrorCode;
import com.examguard.common.storage.MinioStorageService;
import com.examguard.modules.audit.service.AuditService;
import org.springframework.beans.factory.annotation.Value;
import com.examguard.modules.system.dto.SystemDtos.*;
import com.examguard.modules.system.entity.BackgroundJobLogEntity;
import com.examguard.modules.system.entity.SystemSettingEntity;
import com.examguard.modules.system.repository.BackgroundJobLogRepository;
import com.examguard.modules.system.repository.SystemSettingRepository;
import com.examguard.security.ExamGuardPrincipal;
import com.examguard.security.SecurityUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Service
public class SystemAdminService {

    private final SystemSettingRepository settingRepository;
    private final BackgroundJobLogRepository jobLogRepository;
    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate redisTemplate;
    private final MinioStorageService storageService;
    private final String aiBaseUrl;
    private final PrivacyRetentionJobService retentionJobService;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;
    private final HttpClient healthHttpClient;

    public SystemAdminService(
            SystemSettingRepository settingRepository,
            BackgroundJobLogRepository jobLogRepository,
            JdbcTemplate jdbcTemplate,
            StringRedisTemplate redisTemplate,
            MinioStorageService storageService,
            @Value("${app.ai.base-url:http://ai-service:8000}") String aiBaseUrl,
            PrivacyRetentionJobService retentionJobService,
            AuditService auditService,
            ObjectMapper objectMapper
    ) {
        this.settingRepository = settingRepository;
        this.jobLogRepository = jobLogRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.redisTemplate = redisTemplate;
        this.storageService = storageService;
        this.aiBaseUrl = aiBaseUrl;
        this.retentionJobService = retentionJobService;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
        this.healthHttpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build();
    }

    @Transactional(readOnly = true)
    public List<SystemSettingView> listSettings() {
        return settingRepository.findAllByOrderByCategoryAscKeyAsc().stream()
                .map(this::toView)
                .toList();
    }

    @Transactional
    public SystemSettingView updateSetting(String key, UpdateSettingRequest req) {
        ExamGuardPrincipal actor = SecurityUtils.requirePrincipal();
        SystemSettingEntity entity = settingRepository.findById(key)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND, "System setting not found: " + key));

        validateSettingValue(key, req.value());

        Object oldValue = parseJsonValue(entity.getValueJson());
        String newJson = writeJson(req.value());
        Instant now = Instant.now();

        entity.setValueJson(newJson);
        entity.setUpdatedBy(actor.userId());
        entity.setUpdatedAt(now);
        settingRepository.save(entity);

        auditService.record(
                "SYSTEM_SETTING_UPDATE",
                "SYSTEM_SETTING",
                key,
                req.reason().trim(),
                Map.of("key", key, "value", oldValue != null ? oldValue : "null"),
                Map.of("key", key, "value", req.value())
        );

        return toView(entity);
    }

    public RetentionRunResult triggerRetentionNow(String reason) {
        auditService.record(
                "PRIVACY_RETENTION_TRIGGERED",
                "SYSTEM_JOB",
                "RETENTION_MANUAL",
                reason.trim(),
                null,
                Map.of("trigger", "MANUAL_ADMIN")
        );
        return retentionJobService.runAllRetentionJobs("MANUAL_ADMIN");
    }

    @Transactional(readOnly = true)
    public SystemHealthOverview getSystemHealth() {
        List<ServiceComponentHealth> services = new ArrayList<>();
        services.add(new ServiceComponentHealth("API Core", "UP", 1, "Spring Boot 3.4 / Java 21"));
        services.add(checkPostgres());
        services.add(checkRedis());
        services.add(checkMinio());
        services.add(checkAiService());
        services.add(new ServiceComponentHealth("WebSocket STOMP", "UP", 1, "Endpoint /ws sẵn sàng"));

        boolean anyDown = services.stream().anyMatch(s -> "DOWN".equals(s.status()));
        boolean anyDegraded = services.stream().anyMatch(s -> "DEGRADED".equals(s.status()));
        String overall = anyDown ? "DEGRADED" : (anyDegraded ? "DEGRADED" : "UP");

        List<BackgroundJobLogView> jobs = jobLogRepository.findTop30ByOrderByStartedAtDesc().stream()
                .map(this::toJobView)
                .toList();

        return new SystemHealthOverview(overall, Instant.now(), services, jobs);
    }

    private ServiceComponentHealth checkPostgres() {
        long start = System.nanoTime();
        try {
            Integer ok = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            long ms = Math.max(1L, (System.nanoTime() - start) / 1_000_000L);
            return new ServiceComponentHealth("PostgreSQL 16", ok != null && ok == 1 ? "UP" : "DOWN", ms, "Kết nối ổn định");
        } catch (Exception ex) {
            long ms = Math.max(1L, (System.nanoTime() - start) / 1_000_000L);
            return new ServiceComponentHealth("PostgreSQL 16", "DOWN", ms, "Không kết nối được cơ sở dữ liệu");
        }
    }

    private ServiceComponentHealth checkRedis() {
        long start = System.nanoTime();
        try {
            String pong = redisTemplate.execute((RedisConnection conn) -> conn.ping());
            long ms = Math.max(1L, (System.nanoTime() - start) / 1_000_000L);
            boolean ok = pong != null && pong.equalsIgnoreCase("PONG");
            return new ServiceComponentHealth("Redis 7", ok ? "UP" : "DOWN", ms, ok ? "Phản hồi PONG" : "Không phản hồi");
        } catch (Exception ex) {
            long ms = Math.max(1L, (System.nanoTime() - start) / 1_000_000L);
            return new ServiceComponentHealth("Redis 7", "DOWN", ms, "Mất kết nối bộ nhớ đệm");
        }
    }

    private ServiceComponentHealth checkMinio() {
        long start = System.nanoTime();
        boolean ok = storageService.ping();
        long ms = Math.max(1L, (System.nanoTime() - start) / 1_000_000L);
        return new ServiceComponentHealth("MinIO Object Storage", ok ? "UP" : "DOWN", ms,
                ok ? "Kho lưu trữ nội bộ sẵn sàng" : "Không thể kết nối kho tệp nội bộ");
    }

    private ServiceComponentHealth checkAiService() {
        long start = System.nanoTime();
        try {
            String baseUrl = aiBaseUrl;
            if (baseUrl == null || baseUrl.isBlank()) {
                return new ServiceComponentHealth("AI Service", "DEGRADED", 1, "Chưa cấu hình URL dịch vụ AI");
            }
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl.replaceAll("/+$", "") + "/ready"))
                    .timeout(Duration.ofSeconds(3))
                    .GET()
                    .build();
            HttpResponse<String> resp = healthHttpClient.send(req, HttpResponse.BodyHandlers.ofString());
            long ms = Math.max(1L, (System.nanoTime() - start) / 1_000_000L);
            if (resp.statusCode() == 200) {
                return new ServiceComponentHealth("AI Service (InsightFace)", "UP", ms, "Mô hình đã nạp sẵn sàng");
            }
            return new ServiceComponentHealth("AI Service (InsightFace)", "DEGRADED", ms, "Đang khởi tạo mô hình");
        } catch (Exception ex) {
            long ms = Math.max(1L, (System.nanoTime() - start) / 1_000_000L);
            return new ServiceComponentHealth("AI Service (InsightFace)", "DOWN", ms, "Dịch vụ AI tạm gián đoạn");
        }
    }

    private void validateSettingValue(String key, Object value) {
        switch (key) {
            case "ai.similarity_threshold" -> {
                double v = toDouble(value);
                if (v < 0.15 || v > 0.90) {
                    throw new AppException(ErrorCode.VALIDATION_FAILED, "similarity_threshold must be between 0.15 and 0.90");
                }
            }
            case "retention.evidence_days", "retention.face_profile_days" -> {
                int days = toInt(value);
                if (days < 1 || days > 3650) {
                    throw new AppException(ErrorCode.VALIDATION_FAILED, "retention days must be between 1 and 3650");
                }
            }
            case "auth.max_failed_logins" -> {
                int n = toInt(value);
                if (n < 3 || n > 20) {
                    throw new AppException(ErrorCode.VALIDATION_FAILED, "max_failed_logins must be between 3 and 20");
                }
            }
            case "auth.lockout_minutes" -> {
                int n = toInt(value);
                if (n < 1 || n > 1440) {
                    throw new AppException(ErrorCode.VALIDATION_FAILED, "lockout_minutes must be between 1 and 1440");
                }
            }
            default -> {
                // Allowed general setting
            }
        }
    }

    private static double toDouble(Object v) {
        if (v instanceof Number n) return n.doubleValue();
        try {
            return Double.parseDouble(String.valueOf(v));
        } catch (Exception ex) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Expected numeric value");
        }
    }

    private static int toInt(Object v) {
        if (v instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(String.valueOf(v));
        } catch (Exception ex) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Expected integer value");
        }
    }

    private SystemSettingView toView(SystemSettingEntity e) {
        return new SystemSettingView(
                e.getKey(),
                parseJsonValue(e.getValueJson()),
                e.getCategory(),
                e.getDescription(),
                e.getUpdatedBy(),
                e.getUpdatedAt()
        );
    }

    private BackgroundJobLogView toJobView(BackgroundJobLogEntity j) {
        Map<String, Object> summary = null;
        if (j.getSummaryJson() != null && !j.getSummaryJson().isBlank()) {
            try {
                summary = objectMapper.readValue(j.getSummaryJson(), new TypeReference<>() {});
            } catch (Exception ignored) {
            }
        }
        return new BackgroundJobLogView(
                j.getId(), j.getJobName(), j.getStartedAt(), j.getFinishedAt(),
                j.getStatus(), j.getProcessedCount(), summary, j.getErrorCode()
        );
    }

    private Object parseJsonValue(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            return objectMapper.readValue(json, Object.class);
        } catch (Exception ex) {
            return json;
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Cannot serialize setting value");
        }
    }
}
