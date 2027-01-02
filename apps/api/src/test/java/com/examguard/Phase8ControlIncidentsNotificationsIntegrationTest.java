package com.examguard;

import com.examguard.modules.attempts.entity.AttemptQuestionEntity;
import com.examguard.modules.attempts.entity.ExamAttemptEntity;
import com.examguard.modules.attempts.entity.StudentAnswerEntity;
import com.examguard.modules.attempts.repository.AttemptQuestionRepository;
import com.examguard.modules.attempts.repository.AttemptSnapshotRepository;
import com.examguard.modules.attempts.repository.ExamAttemptRepository;
import com.examguard.modules.attempts.repository.StudentAnswerRepository;
import com.examguard.modules.audit.repository.AuditLogRepository;
import com.examguard.modules.control.repository.AttemptExtensionRepository;
import com.examguard.modules.control.repository.AttemptInterventionRepository;
import com.examguard.modules.incidents.repository.ExamIncidentRepository;
import com.examguard.modules.incidents.repository.RecoveryActionRepository;
import com.examguard.modules.notifications.repository.NotificationRepository;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class Phase8ControlIncidentsNotificationsIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private ExamAttemptRepository attemptRepository;
    @Autowired private AttemptQuestionRepository attemptQuestionRepository;
    @Autowired private StudentAnswerRepository studentAnswerRepository;
    @Autowired private AttemptSnapshotRepository snapshotRepository;
    @Autowired private AttemptExtensionRepository extensionRepository;
    @Autowired private AttemptInterventionRepository interventionRepository;
    @Autowired private ExamIncidentRepository incidentRepository;
    @Autowired private RecoveryActionRepository recoveryActionRepository;
    @Autowired private NotificationRepository notificationRepository;
    @Autowired private AuditLogRepository auditLogRepository;
    @Autowired private WebSocketAuthChannelInterceptor wsInterceptor;

    private record UserAuth(String userId, String token) {}

    private UserAuth loginAs(String username, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "password", password,
                                "deviceFingerprint", "phase8-it"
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

    private String createQuestion(String token, String subjectId, String code, String stem) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/questions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subjectId", subjectId,
                                "questionType", "SINGLE_CHOICE",
                                "difficulty", "MEDIUM",
                                "points", 3.5,
                                "contentText", stem,
                                "options", List.of(
                                        Map.of("labelText", "Đáp án đúng " + code, "correct", true),
                                        Map.of("labelText", "Đáp án nhiễu 1 " + code, "correct", false),
                                        Map.of("labelText", "Đáp án nhiễu 2 " + code, "correct", false)
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(r.getResponse().getContentAsString()).get("id").asText();
    }

    @Test
    void fullTeacherControlCommandsResetReshuffleReissueIncidentsAndNotifications() throws Exception {
        UserAuth admin = loginAs("admin", "Admin@123456");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        UserAuth teacher = createUser(admin.token(), "gv8_" + suffix.toLowerCase(), "TEACHER");
        UserAuth proctorLimited = createUser(admin.token(), "gt8_" + suffix.toLowerCase(), "PROCTOR");
        UserAuth student = createUser(admin.token(), "sv8_" + suffix.toLowerCase(), "STUDENT");
        UserAuth otherStudent = createUser(admin.token(), "sv8b_" + suffix.toLowerCase(), "STUDENT");

        // 1. Seed Org -> Dept -> Subject -> 3 Questions -> 2 Published Exam Versions -> LIVE Session
        String orgId = objectMapper.readTree(mockMvc.perform(post("/api/v1/organizations")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", "O8-" + suffix, "name", "Org8 " + suffix))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String deptId = objectMapper.readTree(mockMvc.perform(post("/api/v1/departments")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("organizationId", orgId, "code", "D8-" + suffix, "name", "Dept8 " + suffix))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String subjectId = objectMapper.readTree(mockMvc.perform(post("/api/v1/subjects")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("departmentId", deptId, "code", "S8-" + suffix, "name", "Subj8 " + suffix, "credits", 3))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String q1 = createQuestion(teacher.token(), subjectId, "Q8A-" + suffix, "Câu hỏi 1 Phase 8?");
        String q2 = createQuestion(teacher.token(), subjectId, "Q8B-" + suffix, "Câu hỏi 2 Phase 8?");
        String q3 = createQuestion(teacher.token(), subjectId, "Q8C-" + suffix, "Câu hỏi 3 Phase 8?");

        // The default policy requires a face check; this test is about teacher control, so opt out explicitly.
        String policyId = objectMapper.readTree(mockMvc.perform(post("/api/v1/exam-policies")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("name", "Policy P8 " + suffix),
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
                                Map.entry("captureEvidenceOnAlert", false)
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        // Exam 1 (published version 1)
        String exam1Id = objectMapper.readTree(mockMvc.perform(post("/api/v1/exams")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subjectId", subjectId,
                                "code", "EX8A-" + suffix,
                                "title", "Đề gốc Phase 8",
                                "durationMinutes", 30,
                                "passingScore", 5.0,
                                "shuffleQuestions", false,
                                "shuffleOptions", false,
                                "variantCount", 1,
                                "policyId", policyId,
                                "questionItems", List.of(
                                        Map.of("questionId", q1, "points", 4.0),
                                        Map.of("questionId", q2, "points", 3.0),
                                        Map.of("questionId", q3, "points", 3.0)
                                )
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String examVersion1Id = objectMapper.readTree(mockMvc.perform(post("/api/v1/exams/" + exam1Id + "/publish")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Phát hành đề 1 Phase 8"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("activeVersion").get("id").asText();

        // Exam 2 (second published exam version for Reissue Exam test)
        String exam2Id = objectMapper.readTree(mockMvc.perform(post("/api/v1/exams")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subjectId", subjectId,
                                "code", "EX8B-" + suffix,
                                "title", "Đề dự phòng Phase 8",
                                "durationMinutes", 30,
                                "passingScore", 5.0,
                                "shuffleQuestions", true,
                                "shuffleOptions", true,
                                "variantCount", 1,
                                "policyId", policyId,
                                "questionItems", List.of(
                                        Map.of("questionId", q1, "points", 4.0),
                                        Map.of("questionId", q2, "points", 3.0),
                                        Map.of("questionId", q3, "points", 3.0)
                                )
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String examVersion2Id = objectMapper.readTree(mockMvc.perform(post("/api/v1/exams/" + exam2Id + "/publish")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Phát hành đề 2 Phase 8"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("activeVersion").get("id").asText();

        // Create LIVE session
        Instant now = Instant.now();
        String sessionId = objectMapper.readTree(mockMvc.perform(post("/api/v1/sessions")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examVersionId", examVersion1Id,
                                "code", "CA8-" + suffix,
                                "title", "Ca thi Control Center " + suffix,
                                "checkinOpenAt", now.minusSeconds(300).toString(),
                                "startsAt", now.minusSeconds(60).toString(),
                                "endsAt", now.plusSeconds(7200).toString(),
                                "durationMinutes", 30,
                                "gracePeriodSeconds", 30,
                                "maxAttempts", 1,
                                "studentIds", List.of(student.userId())
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .get("summary").get("id").asText();

        // Assign limited proctor (canExtendTime = false, canPauseResume = false)
        mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/proctors")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "userId", proctorLimited.userId(),
                                "roleType", "PROCTOR",
                                "canExtendTime", false,
                                "canPauseResume", false
                        ))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/transition")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("targetStatus", "SCHEDULED"))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/transition")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("targetStatus", "READY"))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/transition")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("targetStatus", "LIVE"))))
                .andExpect(status().isOk());

        // 2. Student checks in, starts attempt, and saves answers to Q1 and Q2
        String attempt1Id = objectMapper.readTree(mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/attempts/enter")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("deviceFingerprint", "sv8-device-1"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("attemptId").asText();

        JsonNode workspace = objectMapper.readTree(mockMvc.perform(post("/api/v1/attempts/" + attempt1Id + "/start")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("deviceFingerprint", "sv8-device-1"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        String evq1Id = workspace.get("questions").get(0).get("examVersionQuestionId").asText();
        String opt1Id = workspace.get("questions").get(0).get("options").get(0).get("optionId").asText();
        String evq2Id = workspace.get("questions").get(1).get("examVersionQuestionId").asText();
        String opt2Id = workspace.get("questions").get(1).get("options").get(1).get("optionId").asText();

        mockMvc.perform(put("/api/v1/attempts/" + attempt1Id + "/answers")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examVersionQuestionId", evq1Id,
                                "selectedOptionIds", List.of(opt1Id),
                                "idempotencyKey", "k8-1-" + suffix
                        ))))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/v1/attempts/" + attempt1Id + "/answers")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examVersionQuestionId", evq2Id,
                                "selectedOptionIds", List.of(opt2Id),
                                "idempotencyKey", "k8-2-" + suffix
                        ))))
                .andExpect(status().isOk());

        // 3. RBAC & Mandatory Reason Checks
        // Missing reason -> 400 VALIDATION_FAILED
        mockMvc.perform(post("/api/v1/attempts/" + attempt1Id + "/extend-time")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("minutes", 5, "reason", ""))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        // Student calling control endpoint -> 403 ACCESS_DENIED
        mockMvc.perform(post("/api/v1/attempts/" + attempt1Id + "/extend-time")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("minutes", 5, "reason", "Tự gia hạn trái phép"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        // Proctor with canExtendTime=false -> 403 ACCESS_DENIED
        mockMvc.perform(post("/api/v1/attempts/" + attempt1Id + "/extend-time")
                        .header("Authorization", "Bearer " + proctorLimited.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("minutes", 5, "reason", "Thử gia hạn khi không được cấp quyền"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        // 4. Control Dashboard API
        mockMvc.perform(get("/api/v1/sessions/" + sessionId + "/control")
                        .header("Authorization", "Bearer " + teacher.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.counters.totalStudents").value(1))
                .andExpect(jsonPath("$.counters.inProgress").value(1))
                .andExpect(jsonPath("$.students[0].attemptId").value(attempt1Id));

        // 5. Open Incident manually + test full 9-state lifecycle + link recovery actions
        String incidentId = objectMapper.readTree(mockMvc.perform(post("/api/v1/incidents")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sessionId", sessionId,
                                "attemptId", attempt1Id,
                                "studentId", student.userId(),
                                "incidentType", "NETWORK_DISCONNECT",
                                "severity", "HIGH",
                                "summary", "Thí sinh mất kết nối phòng thi tạm thời",
                                "description", "Ghi nhận gián đoạn mạng LAN 2 phút tại vị trí thí sinh."
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.summary.status").value("OPEN"))
                .andReturn().getResponse().getContentAsString()).get("summary").get("id").asText();

        // Assign incident
        mockMvc.perform(post("/api/v1/incidents/" + incidentId + "/assign")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "assigneeId", teacher.userId(),
                                "note", "Phân công giảng viên trực ca xử lý trực tiếp"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.currentAssigneeId").value(teacher.userId()));

        // Invalid transition OPEN -> CLOSED rejected
        mockMvc.perform(post("/api/v1/incidents/" + incidentId + "/transition")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "targetStatus", "CLOSED",
                                "note", "Thử đóng tắt không hợp lệ"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));

        // Walk OPEN -> ACKNOWLEDGED -> IN_PROGRESS -> WAITING_STUDENT -> IN_PROGRESS
        for (String target : List.of("ACKNOWLEDGED", "IN_PROGRESS", "WAITING_STUDENT", "IN_PROGRESS")) {
            mockMvc.perform(post("/api/v1/incidents/" + incidentId + "/transition")
                            .header("Authorization", "Bearer " + teacher.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "targetStatus", target,
                                    "note", "Chuyển trạng thái sang " + target
                            ))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.summary.status").value(target));
        }

        // 6. Time Management: Individual Extend (+5m) linked to Incident + Session Extend (+3m)
        Instant deadlineBefore = attemptRepository.findById(UUID.fromString(attempt1Id)).orElseThrow().getDeadlineAt();

        mockMvc.perform(post("/api/v1/attempts/" + attempt1Id + "/extend-time")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "minutes", 5,
                                "reason", "Bù thời gian mất kết nối mạng LAN",
                                "incidentId", incidentId
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addedMinutes").value(5));

        Instant deadlineAfterIndiv = attemptRepository.findById(UUID.fromString(attempt1Id)).orElseThrow().getDeadlineAt();
        assertThat(deadlineAfterIndiv).isEqualTo(deadlineBefore.plusSeconds(300));
        assertThat(extensionRepository.findByAttemptIdOrderByCreatedAtDesc(UUID.fromString(attempt1Id))).hasSize(1);
        assertThat(recoveryActionRepository.findByIncidentIdOrderByCreatedAtDesc(UUID.fromString(incidentId))).hasSize(1);

        // Session-wide extend (+3m)
        mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/extend-time")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "minutes", 3,
                                "scope", "SESSION",
                                "reason", "Bù thời gian phát loa thông báo đầu giờ"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.affectedAttempts").value(1));

        Instant deadlineAfterSession = attemptRepository.findById(UUID.fromString(attempt1Id)).orElseThrow().getDeadlineAt();
        assertThat(deadlineAfterSession).isEqualTo(deadlineAfterIndiv.plusSeconds(180));

        // 7. Pause & Resume (creates snapshot + compensates pause duration)
        mockMvc.perform(post("/api/v1/attempts/" + attempt1Id + "/pause")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "reason", "Kiểm tra sự cố thiết bị phòng thi"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAUSED"));

        Thread.sleep(1100); // Ensure >= 1s pause compensation

        mockMvc.perform(post("/api/v1/attempts/" + attempt1Id + "/resume")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "reason", "Đã khắc phục thiết bị, cho tiếp tục làm bài"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));

        ExamAttemptEntity afterResume = attemptRepository.findById(UUID.fromString(attempt1Id)).orElseThrow();
        assertThat(afterResume.getAccumulatedPauseSeconds()).isGreaterThanOrEqualTo(1);
        assertThat(afterResume.getDeadlineAt()).isAfter(deadlineAfterSession);

        // 8. Reshuffle: Answers MUST remain mapped to the exact same examVersionQuestionId & optionId!
        mockMvc.perform(post("/api/v1/attempts/" + attempt1Id + "/reshuffle")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "reason", "Đảo lại thứ tự câu hỏi và đáp án theo yêu cầu hội đồng"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reshuffled").value(true));

        List<AttemptQuestionEntity> reshuffledAqs = attemptQuestionRepository
                .findByAttemptIdOrderByDisplayOrderAsc(UUID.fromString(attempt1Id));
        assertThat(reshuffledAqs).hasSize(3);
        StudentAnswerEntity ans1After = studentAnswerRepository
                .findByAttemptIdAndExamVersionQuestionId(UUID.fromString(attempt1Id), UUID.fromString(evq1Id))
                .orElseThrow();
        StudentAnswerEntity ans2After = studentAnswerRepository
                .findByAttemptIdAndExamVersionQuestionId(UUID.fromString(attempt1Id), UUID.fromString(evq2Id))
                .orElseThrow();
        assertThat(ans1After.getSelectedOptionIdsJson()).contains(opt1Id);
        assertThat(ans2After.getSelectedOptionIdsJson()).contains(opt2Id);

        // 9. Request Reverification & Send Student Message -> Verify In-App Notifications
        mockMvc.perform(post("/api/v1/attempts/" + attempt1Id + "/request-reverification")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "reason", "Kiểm tra lại danh tính thí sinh giữa giờ"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reverificationRequested").value(true));

        mockMvc.perform(post("/api/v1/attempts/" + attempt1Id + "/message")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "Vui lòng điều chỉnh camera chính diện và giữ ánh sáng ổn định.",
                                "reason", "Nhắc nhở góc camera thí sinh"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sent").value(true));

        // Student checks unread notifications and marks them read
        JsonNode notifList = objectMapper.readTree(mockMvc.perform(get("/api/v1/notifications")
                        .header("Authorization", "Bearer " + student.token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(notifList.get("totalItems").asLong()).isGreaterThanOrEqualTo(4);
        String firstNotifId = notifList.get("items").get(0).get("id").asText();

        mockMvc.perform(get("/api/v1/notifications/unread-count")
                        .header("Authorization", "Bearer " + student.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").isNumber());

        mockMvc.perform(post("/api/v1/notifications/" + firstNotifId + "/read")
                        .header("Authorization", "Bearer " + student.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.read").value(true));

        mockMvc.perform(post("/api/v1/notifications/read-all")
                        .header("Authorization", "Bearer " + student.token()))
                .andExpect(status().isOk());
        assertThat(notificationRepository.countByRecipientIdAndChannelAndReadFalse(UUID.fromString(student.userId()), "IN_APP")).isZero();

        // 10. Reset Attempt -> Old attempt preserves answers & snapshots, new attempt links previousAttemptId
        JsonNode resetRes = objectMapper.readTree(mockMvc.perform(post("/api/v1/attempts/" + attempt1Id + "/reset")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "voidOldAttempt", false,
                                "reason", "Cấp lại lượt thi mới do sự cố máy tính phòng thi",
                                "incidentId", incidentId
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.oldStatus").value("RESET"))
                .andExpect(jsonPath("$.newAttemptNo").value(2))
                .andReturn().getResponse().getContentAsString());

        String attempt2Id = resetRes.get("newAttemptId").asText();
        ExamAttemptEntity oldAttempt = attemptRepository.findById(UUID.fromString(attempt1Id)).orElseThrow();
        ExamAttemptEntity newAttempt = attemptRepository.findById(UUID.fromString(attempt2Id)).orElseThrow();
        assertThat(oldAttempt.getStatus()).isEqualTo("RESET");
        assertThat(newAttempt.getPreviousAttemptId()).isEqualTo(oldAttempt.getId());
        // Principle #3: NO hard delete of old answers or snapshots!
        assertThat(studentAnswerRepository.findByAttemptId(oldAttempt.getId())).hasSize(2);
        assertThat(snapshotRepository.findByAttemptIdOrderByCreatedAtDesc(oldAttempt.getId())).isNotEmpty();

        // 11. Start Attempt 2, Force Submit, Reopen (with ATTEMPT_REOPEN), Reissue Exam (v2), Void Attempt 3
        mockMvc.perform(post("/api/v1/attempts/" + attempt2Id + "/start")
                        .header("Authorization", "Bearer " + student.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("deviceFingerprint", "sv8-device-2"))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/attempts/" + attempt2Id + "/force-submit")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "reason", "Thu bài khẩn cấp để kiểm tra kỹ thuật"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTO_SUBMITTED"));

        // Reopen requires ATTEMPT_REOPEN (Admin has all permissions; test both permission check and reopen)
        mockMvc.perform(post("/api/v1/attempts/" + attempt2Id + "/reopen")
                        .header("Authorization", "Bearer " + proctorLimited.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "extraMinutes", 10,
                                "reason", "Giám thị không có quyền mở lại bài"
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/attempts/" + attempt2Id + "/reopen")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "extraMinutes", 10,
                                "reason", "Mở lại bài thi theo biên bản hội đồng thi"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));

        // Reissue Exam with version 2 (voids attempt 2 and creates attempt 3 with version 2)
        JsonNode reissueRes = objectMapper.readTree(mockMvc.perform(post("/api/v1/attempts/" + attempt2Id + "/reissue-exam")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "targetExamVersionId", examVersion2Id,
                                "reason", "Cấp phát phiên bản đề mới theo quyết định hội đồng",
                                "incidentId", incidentId
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.oldStatus").value("VOIDED"))
                .andExpect(jsonPath("$.newAttemptNo").value(3))
                .andReturn().getResponse().getContentAsString());

        String attempt3Id = reissueRes.get("newAttemptId").asText();
        ExamAttemptEntity att3 = attemptRepository.findById(UUID.fromString(attempt3Id)).orElseThrow();
        assertThat(att3.getExamVersionId()).isEqualTo(UUID.fromString(examVersion2Id));
        assertThat(att3.getPreviousAttemptId()).isEqualTo(UUID.fromString(attempt2Id));

        // Void Attempt 3 + Grant Retake + Access Lock/Unlock
        mockMvc.perform(post("/api/v1/attempts/" + attempt3Id + "/void")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "reason", "Hủy lượt thi dự phòng theo yêu cầu xác nhận"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VOIDED"));

        mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/students/" + student.userId() + "/retake")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "reason", "Cấp quyền thi lại chính thức sau sự cố"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessStatus").value("RETAKE_GRANTED"));

        mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/students/" + student.userId() + "/access")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "action", "LOCK",
                                "reason", "Khóa tạm truy cập để đối chiếu biên bản"
                        ))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/students/" + student.userId() + "/access")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "action", "UNLOCK",
                                "reason", "Mở lại quyền truy cập cho thí sinh"
                        ))))
                .andExpect(status().isOk());

        // 12. Resolve -> Close -> Reopen Incident + verify Detail & Audit trail
        mockMvc.perform(post("/api/v1/incidents/" + incidentId + "/notes")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "note", "Đã ghi nhận đầy đủ các bước gia hạn và cấp lại lượt thi."
                        ))))
                .andExpect(status().isOk());

        for (String target : List.of("RESOLVED", "CLOSED", "REOPENED")) {
            mockMvc.perform(post("/api/v1/incidents/" + incidentId + "/transition")
                            .header("Authorization", "Bearer " + teacher.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "targetStatus", target,
                                    "note", "Chuyển sang trạng thái " + target
                            ))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.summary.status").value(target));
        }

        JsonNode incDetail = objectMapper.readTree(mockMvc.perform(get("/api/v1/incidents/" + incidentId)
                        .header("Authorization", "Bearer " + teacher.token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(incDetail.get("recoveryActions").size()).isGreaterThanOrEqualTo(3);
        assertThat(incDetail.get("events").size()).isGreaterThanOrEqualTo(8);

        // Verify Control Detail endpoint returns full history
        JsonNode controlDetail = objectMapper.readTree(mockMvc.perform(get("/api/v1/attempts/" + attempt1Id + "/control-detail")
                        .header("Authorization", "Bearer " + teacher.token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(controlDetail.get("extensions").size()).isGreaterThanOrEqualTo(2);
        assertThat(controlDetail.get("interventions").size()).isGreaterThanOrEqualTo(5);
        assertThat(controlDetail.get("snapshots").size()).isGreaterThanOrEqualTo(2);

        assertThat(interventionRepository.findByAttemptIdOrderByCreatedAtDesc(UUID.fromString(attempt1Id)).size())
                .isGreaterThanOrEqualTo(5);
        assertThat(incidentRepository.findById(UUID.fromString(incidentId))).isPresent();
        assertThat(auditLogRepository.count()).isGreaterThan(10);

        // 13. WebSocket Topic Auth for Student Control & User Notifications
        MessageChannel dummyChannel = mock(MessageChannel.class);
        StompHeaderAccessor connectOwner = StompHeaderAccessor.create(StompCommand.CONNECT);
        connectOwner.addNativeHeader("Authorization", "Bearer " + student.token());
        connectOwner.setLeaveMutable(true);
        Message<?> connectedOwner = wsInterceptor.preSend(MessageBuilder.createMessage(new byte[0], connectOwner.getMessageHeaders()), dummyChannel);
        var ownerUser = StompHeaderAccessor.wrap(connectedOwner).getUser();

        StompHeaderAccessor subOwnControl = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        subOwnControl.setUser(ownerUser);
        subOwnControl.setDestination("/topic/attempts/" + attempt1Id + "/control");
        wsInterceptor.preSend(MessageBuilder.createMessage(new byte[0], subOwnControl.getMessageHeaders()), dummyChannel);

        StompHeaderAccessor subOwnNotif = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        subOwnNotif.setUser(ownerUser);
        subOwnNotif.setDestination("/topic/users/" + student.userId() + "/notifications");
        wsInterceptor.preSend(MessageBuilder.createMessage(new byte[0], subOwnNotif.getMessageHeaders()), dummyChannel);

        // Other student must be denied both topics
        StompHeaderAccessor connectOther = StompHeaderAccessor.create(StompCommand.CONNECT);
        connectOther.addNativeHeader("Authorization", "Bearer " + otherStudent.token());
        connectOther.setLeaveMutable(true);
        Message<?> connectedOther = wsInterceptor.preSend(MessageBuilder.createMessage(new byte[0], connectOther.getMessageHeaders()), dummyChannel);
        var otherUser = StompHeaderAccessor.wrap(connectedOther).getUser();

        StompHeaderAccessor subOtherControl = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        subOtherControl.setUser(otherUser);
        subOtherControl.setDestination("/topic/attempts/" + attempt1Id + "/control");
        assertThatThrownBy(() -> wsInterceptor.preSend(
                MessageBuilder.createMessage(new byte[0], subOtherControl.getMessageHeaders()), dummyChannel))
                .isInstanceOf(AccessDeniedException.class);

        StompHeaderAccessor subOtherNotif = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        subOtherNotif.setUser(otherUser);
        subOtherNotif.setDestination("/topic/users/" + student.userId() + "/notifications");
        assertThatThrownBy(() -> wsInterceptor.preSend(
                MessageBuilder.createMessage(new byte[0], subOtherNotif.getMessageHeaders()), dummyChannel))
                .isInstanceOf(AccessDeniedException.class);
    }
}
