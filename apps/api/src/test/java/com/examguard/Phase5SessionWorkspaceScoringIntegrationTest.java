package com.examguard;

import com.examguard.modules.attempts.entity.ExamAttemptEntity;
import com.examguard.modules.attempts.repository.AnswerHistoryRepository;
import com.examguard.modules.attempts.repository.ExamAttemptRepository;
import com.examguard.modules.attempts.service.AttemptCommandService;
import com.examguard.modules.scoring.repository.ExamResultRepository;
import com.examguard.modules.scoring.repository.ResultRevisionRepository;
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

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class Phase5SessionWorkspaceScoringIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private ExamAttemptRepository attemptRepository;
    @Autowired private AnswerHistoryRepository answerHistoryRepository;
    @Autowired private ExamResultRepository resultRepository;
    @Autowired private ResultRevisionRepository revisionRepository;
    @Autowired private AttemptCommandService attemptCommandService;

    private record UserAuth(String userId, String token) {}

    private UserAuth loginAs(String username, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "password", password,
                                "deviceFingerprint", "phase5-it"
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

    private record ExamFixture(String examVersionId, String q1SourceId, String q2SourceId, String manualPolicyId) {}

    private ExamFixture createPublishedExam(String adminToken, String teacherToken, String suffix) throws Exception {
        String orgId = objectMapper.readTree(mockMvc.perform(post("/api/v1/organizations")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", "O5-" + suffix, "name", "Org " + suffix))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String deptId = objectMapper.readTree(mockMvc.perform(post("/api/v1/departments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("organizationId", orgId, "code", "D5-" + suffix, "name", "Dept " + suffix))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String subjectId = objectMapper.readTree(mockMvc.perform(post("/api/v1/subjects")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("departmentId", deptId, "code", "S5-" + suffix, "name", "Subj " + suffix, "credits", 3))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        // Create a MANUAL_PUBLISH policy without face verification for deterministic Phase 5 testing
        String policyId = objectMapper.readTree(mockMvc.perform(post("/api/v1/exam-policies")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("name", "Policy P5 " + suffix),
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

        // Create 2 questions (5 points each, total 10 points, passingScore 5.0)
        String q1Id = objectMapper.readTree(mockMvc.perform(post("/api/v1/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subjectId", subjectId,
                                "questionType", "SINGLE_CHOICE",
                                "difficulty", "EASY",
                                "points", 5.0,
                                "contentText", "Câu 1 P5: 2 + 2 = ?",
                                "explanationText", "Giải thích bí mật câu 1",
                                "options", List.of(
                                        Map.of("labelText", "4", "correct", true),
                                        Map.of("labelText", "5", "correct", false)
                                )
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String q2Id = objectMapper.readTree(mockMvc.perform(post("/api/v1/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subjectId", subjectId,
                                "questionType", "SINGLE_CHOICE",
                                "difficulty", "MEDIUM",
                                "points", 5.0,
                                "contentText", "Câu 2 P5: 3 * 3 = ?",
                                "explanationText", "Giải thích bí mật câu 2",
                                "options", List.of(
                                        Map.of("labelText", "9", "correct", true),
                                        Map.of("labelText", "6", "correct", false)
                                )
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        // Create & publish exam (no shuffling so option 0 is deterministic for scoring assertions)
        String examId = objectMapper.readTree(mockMvc.perform(post("/api/v1/exams")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subjectId", subjectId,
                                "code", "EX5-" + suffix,
                                "title", "Đề P5 " + suffix,
                                "durationMinutes", 30,
                                "passingScore", 5.0,
                                "shuffleQuestions", false,
                                "shuffleOptions", false,
                                "variantCount", 1,
                                "policyId", policyId,
                                "questionItems", List.of(
                                        Map.of("questionId", q1Id, "points", 5.0),
                                        Map.of("questionId", q2Id, "points", 5.0)
                                )
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        JsonNode pub = objectMapper.readTree(mockMvc.perform(post("/api/v1/exams/" + examId + "/publish")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Phát hành đề cho Phase 5"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        return new ExamFixture(pub.get("activeVersion").get("id").asText(), q1Id, q2Id, policyId);
    }

    @Test
    void fullSessionStateMachineAutosaveIdempotencyDoubleSubmitRecalculateAndSecurity() throws Exception {
        String adminToken = loginAs("admin", "Admin@123456").token();
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        UserAuth teacher = createUser(adminToken, "gv5_" + suffix.toLowerCase(), "TEACHER");
        UserAuth studentA = createUser(adminToken, "sv5a_" + suffix.toLowerCase(), "STUDENT");
        UserAuth studentB = createUser(adminToken, "sv5b_" + suffix.toLowerCase(), "STUDENT");
        UserAuth outsider = createUser(adminToken, "sv5out_" + suffix.toLowerCase(), "STUDENT");

        ExamFixture fx = createPublishedExam(adminToken, teacher.token(), suffix);

        Instant now = Instant.now();
        // 1. Create Exam Session in DRAFT & enroll studentA and studentB
        JsonNode sessJson = objectMapper.readTree(mockMvc.perform(post("/api/v1/sessions")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examVersionId", fx.examVersionId(),
                                "code", "CA5-" + suffix,
                                "title", "Ca thi giữa kỳ " + suffix,
                                "checkinOpenAt", now.minusSeconds(300).toString(),
                                "startsAt", now.minusSeconds(60).toString(),
                                "endsAt", now.plusSeconds(3600).toString(),
                                "durationMinutes", 30,
                                "gracePeriodSeconds", 15,
                                "maxAttempts", 1,
                                "studentIds", List.of(studentA.userId(), studentB.userId())
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.summary.status").value("DRAFT"))
                .andReturn().getResponse().getContentAsString());
        String sessionId = sessJson.get("summary").get("id").asText();

        // 2. Illegal transition DRAFT -> LIVE directly MUST fail (409 INVALID_STATE_TRANSITION)
        mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/transition")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("targetStatus", "LIVE"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));

        // Valid transitions: DRAFT -> SCHEDULED -> READY -> LIVE
        for (String st : List.of("SCHEDULED", "READY", "LIVE")) {
            mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/transition")
                            .header("Authorization", "Bearer " + teacher.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("targetStatus", st))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value(st));
        }

        // 3. Unenrolled student blocked with 403 STUDENT_NOT_IN_SESSION
        mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/attempts/enter")
                        .header("Authorization", "Bearer " + outsider.token()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STUDENT_NOT_IN_SESSION"));

        // 4. Student A enters & starts attempt -> workspace MUST omit isCorrect & explanation!
        JsonNode enteredA = objectMapper.readTree(mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/attempts/enter")
                        .header("Authorization", "Bearer " + studentA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("deviceFingerprint", "dev-a-1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andReturn().getResponse().getContentAsString());
        String attemptAId = enteredA.get("attemptId").asText();

        String workspaceBodyA = mockMvc.perform(post("/api/v1/attempts/" + attemptAId + "/start")
                        .header("Authorization", "Bearer " + studentA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("deviceFingerprint", "dev-a-1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.questions.length()").value(2))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(workspaceBodyA).doesNotContain("isCorrect");
        assertThat(workspaceBodyA).doesNotContain("\"correct\"");
        assertThat(workspaceBodyA).doesNotContain("explanation");
        assertThat(workspaceBodyA).doesNotContain("Giải thích bí mật");

        // 5. Scope check: Student B CANNOT read or write Student A's attempt (403 ACCESS_DENIED)
        mockMvc.perform(get("/api/v1/attempts/" + attemptAId + "/workspace")
                        .header("Authorization", "Bearer " + studentB.token()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        JsonNode wsA = objectMapper.readTree(workspaceBodyA);
        String evq1Id = wsA.get("questions").get(0).get("examVersionQuestionId").asText();
        String evq1OptCorrect = wsA.get("questions").get(0).get("options").get(0).get("optionId").asText();
        String evq2Id = wsA.get("questions").get(1).get("examVersionQuestionId").asText();
        String evq2OptWrong = wsA.get("questions").get(1).get("options").get(1).get("optionId").asText();

        // 6. Autosave Idempotency: sending identical Idempotency-Key twice creates ONLY ONE answer_history row
        String idemKey1 = "idem-q1-" + suffix;
        mockMvc.perform(put("/api/v1/attempts/" + attemptAId + "/answers")
                        .header("Authorization", "Bearer " + studentA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examVersionQuestionId", evq1Id,
                                "selectedOptionIds", List.of(evq1OptCorrect),
                                "idempotencyKey", idemKey1,
                                "clientSequence", 1
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deduplicated").value(false))
                .andExpect(jsonPath("$.answerVersion").value(1));

        mockMvc.perform(put("/api/v1/attempts/" + attemptAId + "/answers")
                        .header("Authorization", "Bearer " + studentA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examVersionQuestionId", evq1Id,
                                "selectedOptionIds", List.of(evq1OptCorrect),
                                "idempotencyKey", idemKey1,
                                "clientSequence", 1
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deduplicated").value(true));

        assertThat(answerHistoryRepository.countByAttemptId(UUID.fromString(attemptAId))).isEqualTo(1L);

        // 7. Version Conflict Guard: stale expectedAnswerVersion < current -> 409 ANSWER_SYNC_CONFLICT
        mockMvc.perform(put("/api/v1/attempts/" + attemptAId + "/answers")
                        .header("Authorization", "Bearer " + studentA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examVersionQuestionId", evq1Id,
                                "selectedOptionIds", List.of(evq1OptCorrect),
                                "idempotencyKey", "idem-stale-" + suffix,
                                "expectedAnswerVersion", 0
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ANSWER_SYNC_CONFLICT"));

        // 8. Interrupt -> Reconnect (different fingerprint flags duplicateDevice) -> Offline Queue Sync for Q2 (wrong answer -> 5/10 score)
        mockMvc.perform(post("/api/v1/attempts/" + attemptAId + "/interrupt")
                        .header("Authorization", "Bearer " + studentA.token()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/attempts/" + attemptAId + "/reconnect")
                        .header("Authorization", "Bearer " + studentA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("deviceFingerprint", "dev-a-2"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.attempt.duplicateDeviceDetected").value(true));

        mockMvc.perform(post("/api/v1/attempts/" + attemptAId + "/answers/sync")
                        .header("Authorization", "Bearer " + studentA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "operations", List.of(Map.of(
                                        "examVersionQuestionId", evq2Id,
                                        "selectedOptionIds", List.of(evq2OptWrong),
                                        "idempotencyKey", "idem-q2-" + suffix,
                                        "clientSequence", 2
                                ))
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].outcome").value("SAVED"));

        // 9. Concurrent Multi-Thread Double-Submit: BOTH return 200, exactly 1 result created
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Callable<Integer> submitCall = () -> mockMvc.perform(post("/api/v1/attempts/" + attemptAId + "/submit")
                        .header("Authorization", "Bearer " + studentA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andReturn().getResponse().getStatus();
        Future<Integer> f1 = pool.submit(submitCall);
        Future<Integer> f2 = pool.submit(submitCall);
        assertThat(f1.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(f2.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        pool.shutdown();

        var resultA = resultRepository.findByAttemptId(UUID.fromString(attemptAId)).orElseThrow();
        assertThat(resultA.getFinalScore().doubleValue()).isEqualTo(5.0);
        assertThat(resultA.isPublished()).isFalse();

        // 10. Before publish, Student A receipt hides finalScore (scorePublished=false)
        mockMvc.perform(get("/api/v1/attempts/" + attemptAId + "/receipt")
                        .header("Authorization", "Bearer " + studentA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scorePublished").value(false))
                .andExpect(jsonPath("$.finalScore").doesNotExist());

        // 11. Teacher recalculates faulty Q2 with AWARD_ALL -> score becomes 10.0, creates ResultRevision v2
        mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/results/recalculate")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceQuestionId", fx.q2SourceId(),
                                "adjustmentType", "AWARD_ALL",
                                "reason", "Câu hỏi số 2 in sai công thức nên cộng điểm toàn ca"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.affectedResults").value(1));

        var updatedResultA = resultRepository.findByAttemptId(UUID.fromString(attemptAId)).orElseThrow();
        assertThat(updatedResultA.getFinalScore().doubleValue()).isEqualTo(10.0);
        assertThat(updatedResultA.getCurrentRevisionNo()).isEqualTo(2);
        assertThat(revisionRepository.findByResultIdOrderByRevisionNoDesc(updatedResultA.getId())).hasSize(1);

        // Publish results -> Student A can now see finalScore 10.0
        mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/results/publish")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Công bố điểm chính thức"))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/attempts/" + attemptAId + "/receipt")
                        .header("Authorization", "Bearer " + studentA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scorePublished").value(true))
                .andExpect(jsonPath("$.finalScore").value(10.0));

        // 12. Server-Authoritative Timer + Auto-Submit Job (Student B)
        String attemptBId = objectMapper.readTree(mockMvc.perform(post("/api/v1/sessions/" + sessionId + "/attempts/enter")
                        .header("Authorization", "Bearer " + studentB.token()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("attemptId").asText();

        mockMvc.perform(post("/api/v1/attempts/" + attemptBId + "/start")
                        .header("Authorization", "Bearer " + studentB.token()))
                .andExpect(status().isOk());

        // Simulate expired server deadline (past grace period)
        ExamAttemptEntity attB = attemptRepository.findById(UUID.fromString(attemptBId)).orElseThrow();
        attB.setDeadlineAt(Instant.now().minusSeconds(120));
        attemptRepository.save(attB);

        // Client attempting to save answer after server deadline MUST fail with 409 ATTEMPT_TIME_EXPIRED
        mockMvc.perform(put("/api/v1/attempts/" + attemptBId + "/answers")
                        .header("Authorization", "Bearer " + studentB.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examVersionQuestionId", evq1Id,
                                "selectedOptionIds", List.of(evq1OptCorrect),
                                "idempotencyKey", "late-save-" + suffix
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ATTEMPT_TIME_EXPIRED"));

        // Auto-submit job picks up expired attempt via FOR UPDATE SKIP LOCKED and scores it
        int processed = attemptCommandService.processExpiredAttempts();
        assertThat(processed).isGreaterThanOrEqualTo(1);
        ExamAttemptEntity afterAuto = attemptRepository.findById(UUID.fromString(attemptBId)).orElseThrow();
        assertThat(afterAuto.getStatus()).isEqualTo("AUTO_SUBMITTED");
        assertThat(resultRepository.findByAttemptId(afterAuto.getId())).isPresent();
    }
}

