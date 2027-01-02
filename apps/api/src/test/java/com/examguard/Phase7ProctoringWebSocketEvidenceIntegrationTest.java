package com.examguard;

import com.examguard.modules.attempts.repository.ExamAttemptRepository;
import com.examguard.modules.face.client.AiFaceClient;
import com.examguard.modules.face.client.AiFaceClient.*;
import com.examguard.modules.proctoring.repository.EvidenceAssetRepository;
import com.examguard.modules.proctoring.repository.ProctoringAlertRepository;
import com.examguard.security.WebSocketAuthChannelInterceptor;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class Phase7ProctoringWebSocketEvidenceIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private WebSocketAuthChannelInterceptor wsInterceptor;
    @Autowired private ProctoringAlertRepository alertRepository;
    @Autowired private EvidenceAssetRepository evidenceAssetRepository;
    @Autowired private ExamAttemptRepository attemptRepository;

    @MockitoBean
    private AiFaceClient aiFaceClient;

    private record UserAuth(String userId, String token) {}

    private UserAuth loginAs(String username, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "password", password,
                                "deviceFingerprint", "phase7-it"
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

    private static float[] unitVector(int hotIndex) {
        float[] v = new float[512];
        v[hotIndex] = 1.0f;
        return v;
    }

    @Test
    void batchDedupContinuousAiAntiFalsePositiveRiskRecalcEvidenceSignedUrlAndWsSecurity() throws Exception {
        String adminToken = loginAs("admin", "Admin@123456").token();
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        UserAuth teacher = createUser(adminToken, "gv7_" + suffix.toLowerCase(), "TEACHER");
        UserAuth assignedProctor = createUser(adminToken, "gt7a_" + suffix.toLowerCase(), "PROCTOR");
        UserAuth outsiderProctor = createUser(adminToken, "gt7b_" + suffix.toLowerCase(), "PROCTOR");
        UserAuth student = createUser(adminToken, "sv7_" + suffix.toLowerCase(), "STUDENT");

        // 1. Seed Subject, Proctoring+Evidence Policy, Question, Exam, LIVE Session
        String orgId = objectMapper.readTree(mockMvc.perform(post("/api/v1/organizations")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", "O7-" + suffix, "name", "Org7 " + suffix))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String deptId = objectMapper.readTree(mockMvc.perform(post("/api/v1/departments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("organizationId", orgId, "code", "D7-" + suffix, "name", "Dept7 " + suffix))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String subjectId = objectMapper.readTree(mockMvc.perform(post("/api/v1/subjects")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("departmentId", deptId, "code", "S7-" + suffix, "name", "Subj7 " + suffix, "credits", 3))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String policyId = objectMapper.readTree(mockMvc.perform(post("/api/v1/exam-policies")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("name", "Proctoring Policy P7 " + suffix),
                                Map.entry("allowBackNavigation", true),
                                Map.entry("allowReviewBeforeSubmit", true),
                                Map.entry("requireFaceVerification", false),
                                Map.entry("requireLiveness", false),
                                Map.entry("enableContinuousAi", true),
                                Map.entry("aiCheckIntervalSeconds", 30),
                                Map.entry("enableBrowserMonitoring", true),
                                Map.entry("requireFullscreen", true),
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
                                "contentText", "Câu 1 P7: STOMP là giao thức chạy trên WebSocket?",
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
                                "code", "EX7-" + suffix,
                                "title", "Đề P7 " + suffix,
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
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Phát hành đề Phase 7"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("activeVersion").get("id").asText();

        Instant now = Instant.now();
        String sessionId = objectMapper.readTree(mockMvc.perform(post("/api/v1/sessions")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examVersionId", evId,
                                "code", "CA7-" + suffix,
                                "title", "Ca thi giám sát " + suffix,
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

        // Assign proctor to session
        mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/proctors")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "userId", assignedProctor.userId(),
                                "roleType", "PROCTOR",
                                "canExtendTime", false,
                                "canPauseResume", false
                        ))))
                .andExpect(status().isOk());

        for (String st : List.of("SCHEDULED", "READY", "LIVE")) {
            mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/transition")
                            .header("Authorization", "Bearer " + teacher.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("targetStatus", st))))
                    .andExpect(status().isOk());
        }

        // Enroll student face profile so continuous identity matching runs
        String jpegB64 = makeValidJpegBase64();
        AiQualityMetrics goodQ = new AiQualityMetrics(120.0, 128.0, 0.14, true, null);
        when(aiFaceClient.enrollExtract(anyString())).thenReturn(new AiEnrollExtractResponse(
                "enr-7", "ENROLL_EXTRACT", "OK", 1, goodQ, unitVector(0), "buffalo_s", "1.0.0", 120
        ));
        mockMvc.perform(post("/api/v1/face/profile/enroll")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("consentAccepted", true, "imageBase64", jpegB64))))
                .andExpect(status().isOk());

        // Student enters and starts exam
        String attemptId = objectMapper.readTree(mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/attempts/enter")
                        .header("Authorization", "Bearer " + student.token()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("attemptId").asText();

        mockMvc.perform(post("/api/v1/attempts/" + attemptId + "/start")
                        .header("Authorization", "Bearer " + student.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt.enableContinuousAi").value(true))
                .andExpect(jsonPath("$.attempt.enableBrowserMonitoring").value(true));

        // 2. Browser Events Batch + Idempotent sequenceNo dedup
        Map<String, Object> batchPayload = Map.of("events", List.of(
                Map.of("eventType", "TAB_HIDDEN", "sequenceNo", 1, "durationMs", 4000),
                Map.of("eventType", "WINDOW_BLUR", "sequenceNo", 2, "durationMs", 3000)
        ));
        mockMvc.perform(post("/api/v1/proctoring/attempts/" + attemptId + "/events/batch")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(batchPayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acceptedCount").value(2))
                .andExpect(jsonPath("$.deduplicatedCount").value(0))
                .andExpect(jsonPath("$.alertsTriggered").value(1));

        // Re-sending exact same batch deduplicates both events
        mockMvc.perform(post("/api/v1/proctoring/attempts/" + attemptId + "/events/batch")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(batchPayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acceptedCount").value(0))
                .andExpect(jsonPath("$.deduplicatedCount").value(2));

        // 3. Continuous AI Anti-False-Positive: 1 isolated NO_FACE -> NO alert; 2nd consecutive -> alert + MinIO evidence!
        when(aiFaceClient.analyzeFrame(anyString())).thenReturn(new AiAnalyzeFrameResponse(
                "ai-nf-1", "ANALYZE_FRAME", "NO_FACE", 0, goodQ, null, List.of("NO_FACE"), null, "buffalo_s", "1.0.0", 95
        ));
        mockMvc.perform(post("/api/v1/proctoring/attempts/" + attemptId + "/ai-frame")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("imageBase64", jpegB64, "triggerReason", "PERIODIC"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alertCreated").value(false));

        mockMvc.perform(post("/api/v1/proctoring/attempts/" + attemptId + "/ai-frame")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("imageBase64", jpegB64, "triggerReason", "PERIODIC"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alertCreated").value(true));

        // 4. Continuous AI Identity Mismatch: 1st sample asks confirmation (no alert); 2nd creates alert, attempt remains IN_PROGRESS!
        when(aiFaceClient.analyzeFrame(anyString())).thenReturn(new AiAnalyzeFrameResponse(
                "ai-mm-1", "ANALYZE_FRAME", "OK", 1, goodQ, new AiHeadPose(0.05, false), List.of(), unitVector(2), "buffalo_s", "1.0.0", 110
        ));
        mockMvc.perform(post("/api/v1/proctoring/attempts/" + attemptId + "/ai-frame")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("imageBase64", jpegB64))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.identityMatched").value(false))
                .andExpect(jsonPath("$.confirmationRequired").value(true))
                .andExpect(jsonPath("$.alertCreated").value(false));

        mockMvc.perform(post("/api/v1/proctoring/attempts/" + attemptId + "/ai-frame")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("imageBase64", jpegB64))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alertCreated").value(true));

        // Principle #5: Attempt MUST remain IN_PROGRESS (never auto-voided)
        assertThat(attemptRepository.findById(UUID.fromString(attemptId)).orElseThrow().getStatus()).isEqualTo("IN_PROGRESS");

        // 5. Inspect Timeline & Explainable Risk Score + FALSE_POSITIVE reduces Risk Score accurately
        JsonNode timeline = objectMapper.readTree(mockMvc.perform(get("/api/v1/proctoring/attempts/" + attemptId + "/timeline")
                        .header("Authorization", "Bearer " + assignedProctor.token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());

        BigDecimal riskBefore = new BigDecimal(timeline.get("riskScore").asText());
        assertThat(riskBefore).isGreaterThan(BigDecimal.ZERO);

        JsonNode noFaceAlert = null;
        for (JsonNode a : timeline.get("alerts")) {
            assertThat(a.get("explanation").has("advisoryNote")).isTrue();
            if ("NO_FACE_PERSISTENT".equals(a.get("alertType").asText())) {
                noFaceAlert = a;
            }
        }
        assertThat(noFaceAlert).isNotNull();
        String alertId = noFaceAlert.get("id").asText();
        String evidenceId = noFaceAlert.get("evidenceAssetId").asText();
        BigDecimal alertContrib = new BigDecimal(noFaceAlert.get("riskContribution").asText());
        assertThat(evidenceAssetRepository.findById(UUID.fromString(evidenceId))).isPresent();

        // Mark FALSE_POSITIVE -> riskScore drops by exact alertContrib
        mockMvc.perform(post("/api/v1/proctoring/alerts/" + alertId + "/review")
                        .header("Authorization", "Bearer " + assignedProctor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "decision", "FALSE_POSITIVE",
                                "note", "Thí sinh cúi xuống nháp trong giây lát"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FALSE_POSITIVE"));

        BigDecimal riskAfter = attemptRepository.findById(UUID.fromString(attemptId)).orElseThrow().getRiskScore();
        assertThat(riskAfter).isEqualByComparingTo(riskBefore.subtract(alertContrib));

        // 6. Private Evidence Signed URL Security (ADR-01)
        // Unassigned proctor & student MUST be blocked (403)
        mockMvc.perform(get("/api/v1/evidence/" + evidenceId + "/access-url")
                        .header("Authorization", "Bearer " + outsiderProctor.token()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        mockMvc.perform(get("/api/v1/evidence/" + evidenceId + "/access-url")
                        .header("Authorization", "Bearer " + student.token()))
                .andExpect(status().isForbidden());

        // Assigned proctor gets signed URL -> valid stream returns 200 JPEG + Cache-Control no-store
        JsonNode accessUrlJson = objectMapper.readTree(mockMvc.perform(get("/api/v1/evidence/" + evidenceId + "/access-url")
                        .header("Authorization", "Bearer " + assignedProctor.token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        String signedUrl = accessUrlJson.get("url").asText();

        mockMvc.perform(get(signedUrl))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(content().contentType(MediaType.IMAGE_JPEG));

        // Expired signed URL (exp in the past) MUST return 403 EVIDENCE_LINK_EXPIRED
        long pastExp = Instant.now().minusSeconds(120).getEpochSecond();
        mockMvc.perform(get("/api/v1/evidence/" + evidenceId + "/content?exp=" + pastExp + "&uid=" + assignedProctor.userId() + "&sig=invalid"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EVIDENCE_LINK_EXPIRED"));

        // 7. WebSocket STOMP Security (ChannelInterceptor)
        MessageChannel dummyChannel = mock(MessageChannel.class);

        // Missing JWT on CONNECT -> denied
        StompHeaderAccessor noAuthConnect = StompHeaderAccessor.create(StompCommand.CONNECT);
        noAuthConnect.setLeaveMutable(true);
        assertThatThrownBy(() -> wsInterceptor.preSend(MessageBuilder.createMessage(new byte[0], noAuthConnect.getMessageHeaders()), dummyChannel))
                .isInstanceOf(AccessDeniedException.class);

        // Student connects cleanly, then tries to SUBSCRIBE to /topic/sessions/{id}/alerts -> DENIED!
        StompHeaderAccessor studentConnect = StompHeaderAccessor.create(StompCommand.CONNECT);
        studentConnect.setNativeHeader("Authorization", "Bearer " + student.token());
        studentConnect.setLeaveMutable(true);
        Message<?> studentConnected = wsInterceptor.preSend(MessageBuilder.createMessage(new byte[0], studentConnect.getMessageHeaders()), dummyChannel);
        assertThat(StompHeaderAccessor.wrap(studentConnected).getUser()).isNotNull();

        StompHeaderAccessor studentSub = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        studentSub.setUser(StompHeaderAccessor.wrap(studentConnected).getUser());
        studentSub.setDestination("/topic/sessions/" + sessionId + "/alerts");
        assertThatThrownBy(() -> wsInterceptor.preSend(MessageBuilder.createMessage(new byte[0], studentSub.getMessageHeaders()), dummyChannel))
                .isInstanceOf(AccessDeniedException.class);

        // Unassigned proctor subscribing to session alerts -> DENIED!
        StompHeaderAccessor outsiderConnect = StompHeaderAccessor.create(StompCommand.CONNECT);
        outsiderConnect.setNativeHeader("Authorization", "Bearer " + outsiderProctor.token());
        outsiderConnect.setLeaveMutable(true);
        Message<?> outsiderConnected = wsInterceptor.preSend(MessageBuilder.createMessage(new byte[0], outsiderConnect.getMessageHeaders()), dummyChannel);
        StompHeaderAccessor outsiderSub = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        outsiderSub.setUser(StompHeaderAccessor.wrap(outsiderConnected).getUser());
        outsiderSub.setDestination("/topic/sessions/" + sessionId + "/alerts");
        assertThatThrownBy(() -> wsInterceptor.preSend(MessageBuilder.createMessage(new byte[0], outsiderSub.getMessageHeaders()), dummyChannel))
                .isInstanceOf(AccessDeniedException.class);

        // Assigned proctor subscribing to session alerts -> ALLOWED!
        StompHeaderAccessor proctorConnect = StompHeaderAccessor.create(StompCommand.CONNECT);
        proctorConnect.setNativeHeader("Authorization", "Bearer " + assignedProctor.token());
        proctorConnect.setLeaveMutable(true);
        Message<?> proctorConnected = wsInterceptor.preSend(MessageBuilder.createMessage(new byte[0], proctorConnect.getMessageHeaders()), dummyChannel);
        StompHeaderAccessor proctorSub = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        proctorSub.setUser(StompHeaderAccessor.wrap(proctorConnected).getUser());
        proctorSub.setDestination("/topic/sessions/" + sessionId + "/alerts");
        assertThat(wsInterceptor.preSend(MessageBuilder.createMessage(new byte[0], proctorSub.getMessageHeaders()), dummyChannel)).isNotNull();

        // Nobody may write to a topic directly, or they could forge server commands to a student
        StompHeaderAccessor forged = StompHeaderAccessor.create(StompCommand.SEND);
        forged.setUser(StompHeaderAccessor.wrap(proctorConnected).getUser());
        forged.setDestination("/topic/sessions/" + sessionId + "/alerts");
        assertThatThrownBy(() -> wsInterceptor.preSend(MessageBuilder.createMessage(new byte[0], forged.getMessageHeaders()), dummyChannel))
                .isInstanceOf(AccessDeniedException.class);
    }
}
