package com.examguard;

import com.examguard.modules.face.client.AiFaceClient;
import com.examguard.modules.face.client.AiFaceClient.*;
import com.examguard.modules.face.entity.FaceProfileEntity;
import com.examguard.modules.face.repository.FaceProfileRepository;
import com.examguard.modules.face.repository.FaceProfileVersionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class Phase6FaceLivenessIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private FaceProfileRepository faceProfileRepository;
    @Autowired private FaceProfileVersionRepository faceProfileVersionRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private AiFaceClient aiFaceClient;

    private record UserAuth(String userId, String token) {}

    private UserAuth loginAs(String username, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "password", password,
                                "deviceFingerprint", "phase6-it"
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

    private String createLiveFaceRequiredSession(String adminToken, String teacherToken, List<String> studentIds, String suffix) throws Exception {
        String orgId = objectMapper.readTree(mockMvc.perform(post("/api/v1/organizations")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", "O6-" + suffix, "name", "Org6 " + suffix))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String deptId = objectMapper.readTree(mockMvc.perform(post("/api/v1/departments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("organizationId", orgId, "code", "D6-" + suffix, "name", "Dept6 " + suffix))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String subjectId = objectMapper.readTree(mockMvc.perform(post("/api/v1/subjects")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("departmentId", deptId, "code", "S6-" + suffix, "name", "Subj6 " + suffix, "credits", 3))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String policyId = objectMapper.readTree(mockMvc.perform(post("/api/v1/exam-policies")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("name", "FacePolicy P6 " + suffix),
                                Map.entry("allowBackNavigation", true),
                                Map.entry("allowReviewBeforeSubmit", true),
                                Map.entry("requireFaceVerification", true),
                                Map.entry("requireLiveness", true),
                                Map.entry("enableContinuousAi", false),
                                Map.entry("aiCheckIntervalSeconds", 45),
                                Map.entry("enableBrowserMonitoring", true),
                                Map.entry("requireFullscreen", false),
                                Map.entry("allowReconnectResume", true),
                                Map.entry("maxReconnectGraceSeconds", 300),
                                Map.entry("autoSubmitOnTimeout", true),
                                Map.entry("resultReleaseMode", "MANUAL_PUBLISH"),
                                Map.entry("captureEvidenceOnAlert", false)
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String q1Id = objectMapper.readTree(mockMvc.perform(post("/api/v1/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subjectId", subjectId,
                                "questionType", "SINGLE_CHOICE",
                                "difficulty", "EASY",
                                "points", 10.0,
                                "contentText", "Câu 1 P6: AES-256-GCM dùng khóa bao nhiêu bit?",
                                "options", List.of(
                                        Map.of("labelText", "256 bit", "correct", true),
                                        Map.of("labelText", "64 bit", "correct", false)
                                )
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String examId = objectMapper.readTree(mockMvc.perform(post("/api/v1/exams")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subjectId", subjectId,
                                "code", "EX6-" + suffix,
                                "title", "Đề P6 " + suffix,
                                "durationMinutes", 30,
                                "passingScore", 5.0,
                                "shuffleQuestions", false,
                                "shuffleOptions", false,
                                "variantCount", 1,
                                "policyId", policyId,
                                "questionItems", List.of(Map.of("questionId", q1Id, "points", 10.0))
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        JsonNode pub = objectMapper.readTree(mockMvc.perform(post("/api/v1/exams/" + examId + "/publish")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Phát hành đề Phase 6"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String evId = pub.get("activeVersion").get("id").asText();

        Instant now = Instant.now();
        String sessionId = objectMapper.readTree(mockMvc.perform(post("/api/v1/sessions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examVersionId", evId,
                                "code", "CA6-" + suffix,
                                "title", "Ca thi xác thực khuôn mặt " + suffix,
                                "checkinOpenAt", now.minusSeconds(300).toString(),
                                "startsAt", now.minusSeconds(60).toString(),
                                "endsAt", now.plusSeconds(3600).toString(),
                                "durationMinutes", 30,
                                "gracePeriodSeconds", 30,
                                "maxAttempts", 1,
                                "studentIds", studentIds
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .get("summary").get("id").asText();

        for (String st : List.of("SCHEDULED", "READY", "LIVE")) {
            mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/transition")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("targetStatus", st))))
                    .andExpect(status().isOk());
        }
        return sessionId;
    }

    private static float[] unitVector(int hotIndex) {
        float[] v = new float[512];
        v[hotIndex] = 1.0f;
        return v;
    }

    private static AiQualityMetrics goodQuality() {
        return new AiQualityMetrics(120.5, 130.0, 0.14, true, null);
    }

    @Test
    void fullPhase6EnrollmentFiveDecisionsReplayProtectionSecurityGateAndPurge() throws Exception {
        String adminToken = loginAs("admin", "Admin@123456").token();
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        UserAuth teacher = createUser(adminToken, "gv6_" + suffix.toLowerCase(), "TEACHER");
        UserAuth student1 = createUser(adminToken, "sv6a_" + suffix.toLowerCase(), "STUDENT");
        UserAuth student2 = createUser(adminToken, "sv6b_" + suffix.toLowerCase(), "STUDENT");
        UserAuth student3 = createUser(adminToken, "sv6c_" + suffix.toLowerCase(), "STUDENT");

        String sessionId = createLiveFaceRequiredSession(adminToken, teacher.token(),
                List.of(student1.userId(), student2.userId(), student3.userId()), suffix);

        // 1. Enrollment requires explicit consent (400 FACE_CONSENT_REQUIRED)
        mockMvc.perform(post("/api/v1/face/profile/enroll")
                        .header("Authorization", "Bearer " + student1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "consentAccepted", false,
                                "imageBase64", "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA=="
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FACE_CONSENT_REQUIRED"));

        // 2. Enroll Student 1 (vector hot at index 0) -> stored encrypted in DB, NOT plaintext floats!
        float[] vecS1 = unitVector(0);
        when(aiFaceClient.enrollExtract(anyString())).thenReturn(new AiEnrollExtractResponse(
                "req-1", "ENROLL_EXTRACT", "OK", 1, goodQuality(), vecS1.clone(), "buffalo_s", "1.0.0", 145
        ));

        mockMvc.perform(post("/api/v1/face/profile/enroll")
                        .header("Authorization", "Bearer " + student1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "consentAccepted", true,
                                "imageBase64", "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA=="
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enrolled").value(true))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.modelName").value("buffalo_s"))
                .andExpect(jsonPath("$.versionCount").value(1));

        // Verify raw DB bytea is encrypted (2076 bytes = 12 IV + 2048 ciphertext + 16 tag, NOT plaintext float bytes)
        FaceProfileEntity storedS1 = faceProfileRepository.findByUserId(UUID.fromString(student1.userId())).orElseThrow();
        assertThat(storedS1.getEncryptedEmbedding()).hasSize(12 + 512 * 4 + 16);
        ByteBuffer rawPlain = ByteBuffer.allocate(512 * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (float f : vecS1) rawPlain.putFloat(f);
        byte[] cipherPayloadSlice = java.util.Arrays.copyOfRange(storedS1.getEncryptedEmbedding(), 12, 12 + 512 * 4);
        assertThat(java.util.Arrays.equals(cipherPayloadSlice, rawPlain.array())).isFalse();

        // Re-enroll Student 1 -> archives old encrypted embedding into face_profile_versions!
        when(aiFaceClient.enrollExtract(anyString())).thenReturn(new AiEnrollExtractResponse(
                "req-2", "ENROLL_EXTRACT", "OK", 1, goodQuality(), vecS1.clone(), "buffalo_s", "1.0.0", 150
        ));
        mockMvc.perform(post("/api/v1/face/profile/enroll")
                        .header("Authorization", "Bearer " + student1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "consentAccepted", true,
                                "imageBase64", "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA==",
                                "updateReason", "Cập nhật ảnh đủ sáng hơn"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versionCount").value(2));
        assertThat(faceProfileVersionRepository.countByFaceProfileId(storedS1.getId())).isEqualTo(1L);

        // 3. Student 1 enters face-required session -> AUTHENTICATING; direct start or verify-ready MUST be BLOCKED (403)!
        String attempt1Id = objectMapper.readTree(mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/attempts/enter")
                        .header("Authorization", "Bearer " + student1.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTHENTICATING"))
                .andExpect(jsonPath("$.requireFaceVerification").value(true))
                .andReturn().getResponse().getContentAsString()).get("attemptId").asText();

        mockMvc.perform(post("/api/v1/attempts/" + attempt1Id + "/verify-ready")
                        .header("Authorization", "Bearer " + student1.token()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FACE_VERIFICATION_REQUIRED"));

        mockMvc.perform(post("/api/v1/attempts/" + attempt1Id + "/start")
                        .header("Authorization", "Bearer " + student1.token()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FACE_VERIFICATION_REQUIRED"));

        // 4. Decision #1: RETRY_REQUIRED (Liveness failed / spoof photo) + Anti-replay nonce check!
        JsonNode ch1 = objectMapper.readTree(mockMvc.perform(post("/api/v1/face/challenges")
                        .header("Authorization", "Bearer " + student1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("attemptId", attempt1Id))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nonce").isNotEmpty())
                .andReturn().getResponse().getContentAsString());

        when(aiFaceClient.verifyLiveness(anyString(), anyList())).thenReturn(new AiVerifyLivenessResponse(
                "v-1", "VERIFY_LIVENESS", "LIVENESS_FAILED", false, 0.05, 1, goodQuality(), null, "buffalo_s", "1.0.0", 210
        ));

        List<String> dummyFrames = List.of("f1", "f2", "f3", "f4", "f5", "f6");
        mockMvc.perform(post("/api/v1/face/verify")
                        .header("Authorization", "Bearer " + student1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "challengeId", ch1.get("challengeId").asText(),
                                "nonce", ch1.get("nonce").asText(),
                                "attemptId", attempt1Id,
                                "framesBase64", dummyFrames
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("RETRY_REQUIRED"))
                .andExpect(jsonPath("$.reasonCode").value("LIVENESS_FAILED"))
                .andExpect(jsonPath("$.remainingRetries").value(2));

        // Replay attack using exact same challengeId + nonce MUST fail with 409 CHALLENGE_INVALID_OR_EXPIRED!
        mockMvc.perform(post("/api/v1/face/verify")
                        .header("Authorization", "Bearer " + student1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "challengeId", ch1.get("challengeId").asText(),
                                "nonce", ch1.get("nonce").asText(),
                                "attemptId", attempt1Id,
                                "framesBase64", dummyFrames
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CHALLENGE_INVALID_OR_EXPIRED"));

        // 5. Decision #2: NOT_VERIFIED (Impostor orthogonal vector -> similarity = 0.0 < 0.35)
        JsonNode ch2 = objectMapper.readTree(mockMvc.perform(post("/api/v1/face/challenges")
                        .header("Authorization", "Bearer " + student1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("attemptId", attempt1Id))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        when(aiFaceClient.verifyLiveness(anyString(), anyList())).thenReturn(new AiVerifyLivenessResponse(
                "v-2", "VERIFY_LIVENESS", "OK", true, 0.91, 1, goodQuality(), unitVector(1), "buffalo_s", "1.0.0", 240
        ));

        mockMvc.perform(post("/api/v1/face/verify")
                        .header("Authorization", "Bearer " + student1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "challengeId", ch2.get("challengeId").asText(),
                                "nonce", ch2.get("nonce").asText(),
                                "attemptId", attempt1Id,
                                "framesBase64", dummyFrames
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("NOT_VERIFIED"))
                .andExpect(jsonPath("$.reasonCode").value("FACE_NOT_MATCHED"))
                .andExpect(jsonPath("$.remainingRetries").value(1));

        // 6. Decision #3: VERIFIED (Genuine same vector -> similarity = 1.0 >= 0.35 -> attempt becomes READY -> start succeeds!)
        JsonNode ch3 = objectMapper.readTree(mockMvc.perform(post("/api/v1/face/challenges")
                        .header("Authorization", "Bearer " + student1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("attemptId", attempt1Id))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        when(aiFaceClient.verifyLiveness(anyString(), anyList())).thenReturn(new AiVerifyLivenessResponse(
                "v-3", "VERIFY_LIVENESS", "OK", true, 0.95, 1, goodQuality(), vecS1.clone(), "buffalo_s", "1.0.0", 230
        ));

        mockMvc.perform(post("/api/v1/face/verify")
                        .header("Authorization", "Bearer " + student1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "challengeId", ch3.get("challengeId").asText(),
                                "nonce", ch3.get("nonce").asText(),
                                "attemptId", attempt1Id,
                                "framesBase64", dummyFrames
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("VERIFIED"))
                .andExpect(jsonPath("$.attemptStatus").value("READY"));

        // Now Student 1 CAN start the exam!
        mockMvc.perform(post("/api/v1/attempts/" + attempt1Id + "/start")
                        .header("Authorization", "Bearer " + student1.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt.status").value("IN_PROGRESS"));

        // 7. Decision #4: MANUAL_REVIEW (Student 2 exceeds 3 failed retries -> REQUIRES_REVIEW -> Teacher approves -> READY)
        when(aiFaceClient.enrollExtract(anyString())).thenReturn(new AiEnrollExtractResponse(
                "req-s2", "ENROLL_EXTRACT", "OK", 1, goodQuality(), unitVector(2), "buffalo_s", "1.0.0", 130
        ));
        mockMvc.perform(post("/api/v1/face/profile/enroll")
                        .header("Authorization", "Bearer " + student2.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("consentAccepted", true, "imageBase64", "data:image/jpeg;base64,/9j/4AAQ"))))
                .andExpect(status().isOk());

        String attempt2Id = objectMapper.readTree(mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/attempts/enter")
                        .header("Authorization", "Bearer " + student2.token()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("attemptId").asText();

        when(aiFaceClient.verifyLiveness(anyString(), anyList())).thenReturn(new AiVerifyLivenessResponse(
                "v-s2", "VERIFY_LIVENESS", "OK", true, 0.88, 1, goodQuality(), unitVector(3), "buffalo_s", "1.0.0", 200
        ));
        for (int attempt = 1; attempt <= 3; attempt++) {
            JsonNode ch = objectMapper.readTree(mockMvc.perform(post("/api/v1/face/challenges")
                            .header("Authorization", "Bearer " + student2.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("attemptId", attempt2Id))))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

            String expectedDecision = attempt < 3 ? "NOT_VERIFIED" : "MANUAL_REVIEW";
            mockMvc.perform(post("/api/v1/face/verify")
                            .header("Authorization", "Bearer " + student2.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "challengeId", ch.get("challengeId").asText(),
                                    "nonce", ch.get("nonce").asText(),
                                    "attemptId", attempt2Id,
                                    "framesBase64", dummyFrames
                            ))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.decision").value(expectedDecision));
        }

        // Teacher manually approves Student 2 check-in -> READY -> Student 2 starts exam
        mockMvc.perform(post("/api/v1/attempts/" + attempt2Id + "/approve-checkin")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Đã đối chiếu thẻ sinh viên trực tiếp tại phòng thi"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"));

        mockMvc.perform(post("/api/v1/attempts/" + attempt2Id + "/start")
                        .header("Authorization", "Bearer " + student2.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt.status").value("IN_PROGRESS"));

        // 8. Decision #5: SERVICE_UNAVAILABLE (AI down -> graceful fallback to REQUIRES_REVIEW, zero cheating flag)
        when(aiFaceClient.enrollExtract(anyString())).thenReturn(new AiEnrollExtractResponse(
                "req-s3", "ENROLL_EXTRACT", "OK", 1, goodQuality(), unitVector(4), "buffalo_s", "1.0.0", 130
        ));
        mockMvc.perform(post("/api/v1/face/profile/enroll")
                        .header("Authorization", "Bearer " + student3.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("consentAccepted", true, "imageBase64", "data:image/jpeg;base64,/9j/4AAQ"))))
                .andExpect(status().isOk());

        String attempt3Id = objectMapper.readTree(mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/attempts/enter")
                        .header("Authorization", "Bearer " + student3.token()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("attemptId").asText();

        JsonNode chS3 = objectMapper.readTree(mockMvc.perform(post("/api/v1/face/challenges")
                        .header("Authorization", "Bearer " + student3.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("attemptId", attempt3Id))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        when(aiFaceClient.verifyLiveness(anyString(), anyList()))
                .thenThrow(new AiServiceUnavailableException("Connection refused", 503, "AI_TIMEOUT_OR_NETWORK"));

        mockMvc.perform(post("/api/v1/face/verify")
                        .header("Authorization", "Bearer " + student3.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "challengeId", chS3.get("challengeId").asText(),
                                "nonce", chS3.get("nonce").asText(),
                                "attemptId", attempt3Id,
                                "framesBase64", dummyFrames
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.attemptStatus").value("REQUIRES_REVIEW"))
                .andExpect(jsonPath("$.fallbackToManualReview").value(true));

        // 9. Privacy by Design (Luật BVDLCN 2025): Student 1 revokes & purges biometric data -> ciphertext NULL in DB!
        mockMvc.perform(post("/api/v1/face/profile/purge")
                        .header("Authorization", "Bearer " + student1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Thí sinh yêu cầu xóa dữ liệu khuôn mặt sau khi thi"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enrolled").value(false))
                .andExpect(jsonPath("$.status").value("PURGED"));

        FaceProfileEntity purgedS1 = faceProfileRepository.findByUserId(UUID.fromString(student1.userId())).orElseThrow();
        assertThat(purgedS1.getStatus()).isEqualTo("PURGED");
        assertThat(purgedS1.getEncryptedEmbedding()).isNull();
        Integer nonNullVersions = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM face_profile_versions WHERE face_profile_id = ? AND encrypted_embedding IS NOT NULL",
                Integer.class,
                purgedS1.getId()
        );
        assertThat(nonNullVersions).isZero();

        // 10. RBAC + Admin Purge: Student 1 CANNOT purge Student 2 (403); Admin CAN purge Student 2
        mockMvc.perform(post("/api/v1/face/profile/" + student2.userId() + "/purge")
                        .header("Authorization", "Bearer " + student1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Thử xóa trái phép hồ sơ người khác"))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/face/profile/" + student2.userId() + "/purge")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Quản trị viên xóa dữ liệu hết kỳ theo Luật BVDLCN 2025"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PURGED"));

        FaceProfileEntity purgedS2 = faceProfileRepository.findByUserId(UUID.fromString(student2.userId())).orElseThrow();
        assertThat(purgedS2.getEncryptedEmbedding()).isNull();
    }
}
