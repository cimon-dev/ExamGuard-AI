package com.examguard.modules.face.service;

import com.examguard.config.BiometricProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

@Component
public class FaceSettingsReader {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final BiometricProperties biometricProperties;

    public FaceSettingsReader(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper,
            BiometricProperties biometricProperties
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.biometricProperties = biometricProperties;
    }

    public int getFaceProfileRetentionDays() {
        String raw = readSettingJson("retention.face_profile_days");
        if (raw != null) {
            try {
                JsonNode n = objectMapper.readTree(raw);
                int days = n.asInt(180);
                if (days >= 1 && days <= 3650) {
                    return days;
                }
            } catch (Exception ignored) {
            }
        }
        return 180;
    }

    public int getEvidenceRetentionDays() {
        String raw = readSettingJson("retention.evidence_days");
        if (raw != null) {
            try {
                JsonNode n = objectMapper.readTree(raw);
                int days = n.asInt(30);
                if (days >= 1 && days <= 3650) {
                    return days;
                }
            } catch (Exception ignored) {
            }
        }
        return 30;
    }

    public BigDecimal getSimilarityThreshold(BigDecimal modelDefault) {
        String raw = readSettingJson("ai.similarity_threshold");
        if (raw != null) {
            try {
                JsonNode n = objectMapper.readTree(raw);
                double v = n.asDouble(-1.0);
                if (v > 0.0 && v < 1.0) {
                    return BigDecimal.valueOf(v).setScale(4, RoundingMode.HALF_UP);
                }
            } catch (Exception ignored) {
            }
        }
        if (modelDefault != null) {
            return modelDefault.setScale(4, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(biometricProperties.similarityThreshold()).setScale(4, RoundingMode.HALF_UP);
    }

    private String readSettingJson(String key) {
        List<String> rows = jdbcTemplate.query(
                "SELECT value_json::text FROM system_settings WHERE key = ?",
                (rs, rowNum) -> rs.getString(1),
                key
        );
        return rows.isEmpty() ? null : rows.get(0);
    }
}
