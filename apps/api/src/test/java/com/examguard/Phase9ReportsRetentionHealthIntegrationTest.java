package com.examguard;

import com.examguard.common.storage.MinioStorageService;
import com.examguard.modules.face.entity.FaceProfileEntity;
import com.examguard.modules.face.repository.FaceProfileRepository;
import com.examguard.modules.proctoring.entity.EvidenceAssetEntity;
import com.examguard.modules.proctoring.repository.EvidenceAssetRepository;
import com.examguard.modules.proctoring.service.EvidenceService;
import com.examguard.modules.system.repository.BackgroundJobLogRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class Phase9ReportsRetentionHealthIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private EvidenceService evidenceService;
    @Autowired private EvidenceAssetRepository evidenceRepository;
    @Autowired private FaceProfileRepository faceProfileRepository;
    @Autowired private BackgroundJobLogRepository jobLogRepository;
    @Autowired private MinioStorageService storageService;

    private record UserAuth(String userId, String token) {}

    private UserAuth loginAs(String username, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "password", password,
                                "deviceFingerprint", "phase9-it"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        return new UserAuth(json.get("user").get("id").asText(), json.get("accessToken").asText());
    }

    private UserAuth createUser(String adminToken, String username, String role) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/users")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", username + "@examguard.local",
                                "fullName", "User " + username,
                                "password", "Pass@123456",
                                "roleCodes", List.of(role)
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String uid = objectMapper.readTree(r.getResponse().getContentAsString()).get("id").asText();
        return new UserAuth(uid, TestAccounts.firstSignIn(mockMvc, objectMapper, "127.0.0.1", username, "Pass@123456"));
    }

    private static String makeValidJpegBase64() throws Exception {
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", baos);
        return "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(baos.toByteArray());
    }

    @Test
    void analyticsReportsExportsSystemSettingsHealthAndPrivacyRetentionPurge() throws Exception {
        UserAuth admin = loginAs("admin", "Admin@123456");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        UserAuth teacher = createUser(admin.token(), "gv9_" + suffix.toLowerCase(), "TEACHER");
        UserAuth student = createUser(admin.token(), "sv9_" + suffix.toLowerCase(), "STUDENT");

        // 1. Seed Subject, Policy, Question, Published Exam, LIVE Session
        String orgId = objectMapper.readTree(mockMvc.perform(post("/api/v1/organizations")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", "O9-" + suffix, "name", "Org9 " + suffix))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String deptId = objectMapper.readTree(mockMvc.perform(post("/api/v1/departments")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("organizationId", orgId, "code", "D9-" + suffix, "name", "Dept9 " + suffix))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String subjectId = objectMapper.readTree(mockMvc.perform(post("/api/v1/subjects")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("departmentId", deptId, "code", "S9-" + suffix, "name", "Subj9 " + suffix, "credits", 3))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String policyId = objectMapper.readTree(mockMvc.perform(post("/api/v1/exam-policies")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("name", "Policy P9 " + suffix),
                                Map.entry("allowBackNavigation", true),
                                Map.entry("allowReviewBeforeSubmit", true),
                                Map.entry("requireFaceVerification", false),
                                Map.entry("requireLiveness", false),
                                Map.entry("enableContinuousAi", false),
                                Map.entry("aiCheckIntervalSeconds", 45),
                                Map.entry("enableBrowserMonitoring", true),
                                Map.entry("requireFullscreen", false),
                                Map.entry("allowReconnectResume", true),
                                Map.entry("maxReconnectGraceSeconds", 300),
                                Map.entry("autoSubmitOnTimeout", true),
                                Map.entry("resultReleaseMode", "MANUAL_PUBLISH"),
                                Map.entry("captureEvidenceOnAlert", true)
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String q1Id = objectMapper.readTree(mockMvc.perform(post("/api/v1/questions")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subjectId", subjectId,
                                "questionType", "SINGLE_CHOICE",
                                "difficulty", "EASY",
                                "points", 10.0,
                                "contentText", "Câu 1 P9: AES-256-GCM là mã hóa xác thực?",
                                "options", List.of(
                                        Map.of("labelText", "Đúng", "correct", true),
                                        Map.of("labelText", "Sai", "correct", false)
                                )
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String examId = objectMapper.readTree(mockMvc.perform(post("/api/v1/exams")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subjectId", subjectId,
                                "code", "EX9-" + suffix,
                                "title", "Đề Báo cáo Phase 9 " + suffix,
                                "durationMinutes", 30,
                                "passingScore", 5.0,
                                "shuffleQuestions", false,
                                "shuffleOptions", false,
                                "variantCount", 1,
                                "policyId", policyId,
                                "questionItems", List.of(Map.of("questionId", q1Id, "points", 10.0))
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String evId = objectMapper.readTree(mockMvc.perform(post("/api/v1/exams/" + examId + "/publish")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Phát hành đề Phase 9"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("activeVersion").get("id").asText();

        Instant now = Instant.now();
        String sessionId = objectMapper.readTree(mockMvc.perform(post("/api/v1/sessions")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examVersionId", evId,
                                "code", "CA9-" + suffix,
                                "title", "Ca thi Báo cáo " + suffix,
                                "checkinOpenAt", now.minusSeconds(300).toString(),
                                "startsAt", now.minusSeconds(60).toString(),
                                "endsAt", now.plusSeconds(3600).toString(),
                                "durationMinutes", 30,
                                "gracePeriodSeconds", 30,
                                "maxAttempts", 1,
                                "studentIds", List.of(student.userId())
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .get("summary").get("id").asText();

        for (String st : List.of("SCHEDULED", "READY", "LIVE")) {
            mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/transition")
                            .header("Authorization", "Bearer " + teacher.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("targetStatus", st))))
                    .andExpect(status().isOk());
        }

        // 2. Student completes exam + emits browser events + Teacher opens/resolves incident
        String attemptId = objectMapper.readTree(mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/attempts/enter")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("deviceFingerprint", "sv9-dev"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("attemptId").asText();

        JsonNode ws = objectMapper.readTree(mockMvc.perform(post("/api/v1/attempts/" + attemptId + "/start")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("deviceFingerprint", "sv9-dev"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        String evqId = ws.get("questions").get(0).get("examVersionQuestionId").asText();
        String optCorrectId = ws.get("questions").get(0).get("options").get(0).get("optionId").asText();

        mockMvc.perform(put("/api/v1/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examVersionQuestionId", evqId,
                                "selectedOptionIds", List.of(optCorrectId),
                                "idempotencyKey", "k9-1-" + suffix
                        ))))
                .andExpect(status().isOk());

        // Emit 2 browser events -> triggers 1 alert
        mockMvc.perform(post("/api/v1/proctoring/attempts/" + attemptId + "/events/batch")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("events", List.of(
                                Map.of("eventType", "TAB_HIDDEN", "sequenceNo", 1, "durationMs", 4000),
                                Map.of("eventType", "WINDOW_BLUR", "sequenceNo", 2, "durationMs", 3000)
                        )))))
                .andExpect(status().isOk());

        // Create & resolve an incident with recovery extension
        String incidentId = objectMapper.readTree(mockMvc.perform(post("/api/v1/incidents")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sessionId", sessionId,
                                "attemptId", attemptId,
                                "studentId", student.userId(),
                                "incidentType", "NETWORK_DISCONNECT",
                                "severity", "MEDIUM",
                                "summary", "Gián đoạn mạng ngắn trong ca P9"
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .get("summary").get("id").asText();

        mockMvc.perform(post("/api/v1/attempts/" + attemptId + "/extend-time")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "minutes", 3,
                                "reason", "Bù thời gian gián đoạn mạng",
                                "incidentId", incidentId
                        ))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/incidents/" + incidentId + "/transition")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "targetStatus", "RESOLVED",
                                "note", "Đã bù giờ và xác nhận ổn định"
                        ))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/attempts/" + attemptId + "/submit")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());

        // 3. Verify 3 Analytics Reports
        mockMvc.perform(get("/api/v1/reports/sessions/" + sessionId + "/exam")
                        .header("Authorization", "Bearer " + teacher.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registeredCount").value(1))
                .andExpect(jsonPath("$.submittedCount").value(1))
                .andExpect(jsonPath("$.passCount").value(1))
                .andExpect(jsonPath("$.meanScore").value(10.0))
                .andExpect(jsonPath("$.questionStats[0].correctCount").value(1))
                .andExpect(jsonPath("$.questionStats[0].difficultyIndex").value(1.0));

        mockMvc.perform(get("/api/v1/reports/sessions/" + sessionId + "/proctoring")
                        .header("Authorization", "Bearer " + teacher.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rawEventsTotal").value(2))
                .andExpect(jsonPath("$.alertsTotal").value(1))
                .andExpect(jsonPath("$.reviewedIncidentsTotal").value(1));

        mockMvc.perform(get("/api/v1/reports/sessions/" + sessionId + "/recovery")
                        .header("Authorization", "Bearer " + teacher.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalIncidents").value(1))
                .andExpect(jsonPath("$.resolvedOrClosedIncidents").value(1))
                .andExpect(jsonPath("$.totalRecoveryActions").value(1))
                .andExpect(jsonPath("$.extendCount").value(1));

        // 4. Verify CSV, XLSX, PDF Export & Download + Student RBAC denial
        mockMvc.perform(post("/api/v1/reports/exports")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "reportType", "EXAM_RESULTS",
                                "format", "CSV",
                                "sessionId", sessionId
                        ))))
                .andExpect(status().isForbidden());

        for (String fmt : List.of("CSV", "XLSX", "PDF")) {
            JsonNode exp = objectMapper.readTree(mockMvc.perform(post("/api/v1/reports/exports")
                            .header("Authorization", "Bearer " + teacher.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "reportType", "EXAM_RESULTS",
                                    "format", fmt,
                                    "sessionId", sessionId
                            ))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("READY"))
                    .andReturn().getResponse().getContentAsString());

            byte[] downloaded = mockMvc.perform(get(exp.get("downloadUrl").asText())
                            .header("Authorization", "Bearer " + teacher.token()))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsByteArray();

            assertThat(downloaded.length).isGreaterThan(20);
            if ("PDF".equals(fmt)) {
                assertThat(new String(downloaded, 0, 5)).isEqualTo("%PDF-");
            } else if ("XLSX".equals(fmt)) {
                assertThat(downloaded[0]).isEqualTo((byte) 'P');
                assertThat(downloaded[1]).isEqualTo((byte) 'K');
            }
        }

        // 5. System Settings & Health API (Admin only)
        mockMvc.perform(get("/api/v1/admin/settings")
                        .header("Authorization", "Bearer " + teacher.token()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/admin/settings")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].key").isNotEmpty());

        // Missing reason -> 400
        mockMvc.perform(put("/api/v1/admin/settings/retention.evidence_days")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("value", 45, "reason", ""))))
                .andExpect(status().isBadRequest());

        // Valid update & restore
        mockMvc.perform(put("/api/v1/admin/settings/retention.evidence_days")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("value", 45, "reason", "Cập nhật chính sách lưu trữ kiểm thử"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value(45));

        mockMvc.perform(put("/api/v1/admin/settings/retention.evidence_days")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("value", 30, "reason", "Khôi phục mặc định 30 ngày"))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/health")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.services").isArray());

        // 6. Privacy Retention Job Verification: expired Evidence deleted from MinIO + expired FaceProfile purged!
        EvidenceAssetEntity expiredAsset = evidenceService.storeBase64Snapshot(
                UUID.fromString(attemptId), UUID.fromString(sessionId), "PROCTOR_SNAPSHOT", makeValidJpegBase64());
        assertThat(expiredAsset).isNotNull();
        expiredAsset.setRetentionExpiresAt(Instant.now().minus(2, ChronoUnit.DAYS));
        evidenceRepository.save(expiredAsset);
        assertThat(storageService.objectExists(expiredAsset.getStorageBucket(), expiredAsset.getObjectKey())).isTrue();

        FaceProfileEntity expiredProfile = new FaceProfileEntity();
        expiredProfile.setId(UUID.randomUUID());
        expiredProfile.setUserId(UUID.fromString(student.userId()));
        expiredProfile.setConsentAccepted(true);
        expiredProfile.setConsentVersion("v1.0-test");
        expiredProfile.setConsentedAt(Instant.now().minus(200, ChronoUnit.DAYS));
        expiredProfile.setEncryptedEmbedding(new byte[]{1, 2, 3, 4, 5, 6, 7, 8});
        expiredProfile.setEncryptionKeyVersion((short) 1);
        expiredProfile.setQualityScore(BigDecimal.valueOf(0.95));
        expiredProfile.setStatus("ACTIVE");
        expiredProfile.setRetentionExpiresAt(Instant.now().minus(1, ChronoUnit.DAYS));
        expiredProfile.setCreatedAt(Instant.now().minus(200, ChronoUnit.DAYS));
        expiredProfile.setUpdatedAt(Instant.now().minus(200, ChronoUnit.DAYS));
        faceProfileRepository.save(expiredProfile);

        mockMvc.perform(post("/api/v1/admin/retention/run")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Kiểm chứng job dọn dẹp theo Luật BVDLCN 2025"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.evidencePurged").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.faceProfilesPurged").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));

        // Verify physical object removed from MinIO and DB updated to PURGED
        assertThat(storageService.objectExists(expiredAsset.getStorageBucket(), expiredAsset.getObjectKey())).isFalse();
        EvidenceAssetEntity reloadedAsset = evidenceRepository.findById(expiredAsset.getId()).orElseThrow();
        assertThat(reloadedAsset.getStatus()).isEqualTo("PURGED");
        assertThat(reloadedAsset.getPurgedAt()).isNotNull();

        FaceProfileEntity reloadedProfile = faceProfileRepository.findById(expiredProfile.getId()).orElseThrow();
        assertThat(reloadedProfile.getStatus()).isEqualTo("PURGED");
        assertThat(reloadedProfile.getEncryptedEmbedding()).isNull();

        assertThat(jobLogRepository.findTop30ByOrderByStartedAtDesc())
                .anyMatch(j -> "EVIDENCE_RETENTION_PURGE".equals(j.getJobName()) && "SUCCESS".equals(j.getStatus()))
                .anyMatch(j -> "FACE_PROFILE_RETENTION_PURGE".equals(j.getJobName()) && "SUCCESS".equals(j.getStatus()));
    }
}
