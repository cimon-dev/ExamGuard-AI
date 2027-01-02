package com.examguard;

import com.examguard.modules.attempts.entity.ExamAttemptEntity;
import com.examguard.modules.attempts.repository.ExamAttemptRepository;
import com.examguard.modules.attempts.service.AttemptCommandService;
import com.examguard.modules.face.client.AiFaceClient;
import com.examguard.modules.face.client.AiFaceClient.AiEnrollExtractResponse;
import com.examguard.modules.face.client.AiFaceClient.AiQualityMetrics;
import com.examguard.modules.face.client.AiFaceClient.AiServiceUnavailableException;
import com.examguard.modules.face.client.AiFaceClient.AiVerifyLivenessResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariDataSource;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.sql.DataSource;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** Data scope, schedule, access lock, re-grading and mid-exam face checks around a single attempt. */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class AttemptIntegrityIntegrationTest {

    private static final String IMAGE = "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA==";
    private static final String FIRST_PASSWORD = "Pass@123456";
    private static final AiQualityMetrics GOOD_QUALITY = new AiQualityMetrics(120.5, 130.0, 0.14, true, null);

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private DataSource dataSource;
    @Autowired private ExamAttemptRepository attemptRepository;
    @Autowired private AttemptCommandService attemptCommandService;

    @MockitoBean private AiFaceClient aiFaceClient;

    private record User(String id, String token) {}

    private record Exam(String examId, String versionId, String question1, String question2) {}

    /** Question/option ids as the student sees them; option 0 is always the correct one. */
    private record Workspace(String attemptId, String q1, String q1Right, String q1Wrong, String q2, String q2Right, String q2Wrong) {}

    private String suffix;
    /** Every test signs in several users; its own address keeps it clear of the per-IP login limit. */
    private String clientIp;
    private User admin;
    private User teacher;
    private User student;

    @BeforeEach
    void createActors() throws Exception {
        UUID seed = UUID.randomUUID();
        suffix = seed.toString().substring(0, 8);
        clientIp = "10." + (seed.hashCode() & 0xff) + "." + (seed.hashCode() >> 8 & 0xff) + "." + (seed.hashCode() >> 16 & 0xff);
        admin = login("admin", "Admin@123456");
        teacher = createUser("gv", "TEACHER");
        student = createUser("sv", "STUDENT");
    }

    // ------------------------------------------------------------------ data scope

    @Test
    void anotherTeacherCannotReachTheSessionItsResultsOrTheExam() throws Exception {
        Exam exam = publishExam(teacher, "IMMEDIATE");
        String sessionId = liveSession(teacher, exam, student);
        Workspace ws = startAttempt(sessionId);
        submit(ws);
        String resultId = get(teacher, "/sessions/" + sessionId + "/results").get("results").get(0).get("resultId").asText();

        User stranger = createUser("gvk", "TEACHER");

        denied(stranger, HttpMethod.GET, "/sessions/" + sessionId, null);
        denied(stranger, HttpMethod.POST, "/sessions/" + sessionId + "/students", Map.of("studentIds", List.of(student.id())));
        denied(stranger, HttpMethod.DELETE, "/sessions/" + sessionId + "/students/" + student.id(), null);
        denied(stranger, HttpMethod.POST, "/sessions/" + sessionId + "/proctors", Map.of(
                "userId", stranger.id(), "roleType", "TEACHER", "canExtendTime", true, "canPauseResume", true));
        denied(stranger, HttpMethod.POST, "/sessions/" + sessionId + "/transition", Map.of("targetStatus", "PAUSED"));
        denied(stranger, HttpMethod.GET, "/sessions/" + sessionId + "/results", null);
        denied(stranger, HttpMethod.POST, "/sessions/" + sessionId + "/results/publish", Map.of("reason", "Công bố điểm ca khác"));
        denied(stranger, HttpMethod.POST, "/sessions/" + sessionId + "/results/recalculate", Map.of(
                "sourceQuestionId", exam.question1(), "adjustmentType", "AWARD_ALL", "reason", "Sửa điểm ca khác"));
        denied(stranger, HttpMethod.GET, "/results/" + resultId + "/revisions", null);
        denied(stranger, HttpMethod.GET, "/attempts/" + ws.attemptId() + "/receipt", null);

        denied(stranger, HttpMethod.GET, "/exams/" + exam.examId(), null);
        denied(stranger, HttpMethod.GET, "/exams/" + exam.examId() + "/preview/student", null);
        denied(stranger, HttpMethod.GET, "/exams/" + exam.examId() + "/versions/compare?fromVersion=1&toVersion=1", null);
        denied(stranger, HttpMethod.POST, "/exams/" + exam.examId() + "/clone", Map.of("newCode", "CP-" + suffix, "newTitle", "Bản sao đề"));
        denied(stranger, HttpMethod.POST, "/sessions", sessionBody(exam, List.of(student.id()), -300, -60, "CX-" + suffix));

        assertThat(get(stranger, "/sessions?q=" + suffix).get("items")).isEmpty();
        assertThat(get(stranger, "/exams?q=" + suffix).get("items")).isEmpty();
        assertThat(get(teacher, "/sessions?q=" + suffix).get("items")).hasSize(1);
        assertThat(get(teacher, "/exams?q=" + suffix).get("items")).hasSize(1);
        assertThat(get(admin, "/sessions?q=" + suffix).get("items")).hasSize(1);
    }

    @Test
    void assignedProctorSeesTheSessionButCannotManageIt() throws Exception {
        Exam exam = publishExam(teacher, "IMMEDIATE");
        String sessionId = liveSession(teacher, exam, student);
        User proctor = createUser("gt", "PROCTOR");
        User coTeacher = createUser("gvc", "TEACHER");
        User helper = createUser("gvh", "TEACHER");
        assign(sessionId, proctor, "PROCTOR");
        assign(sessionId, coTeacher, "TEACHER");
        assign(sessionId, helper, "PROCTOR");

        assertThat(get(coTeacher, "/sessions?q=" + suffix).get("items")).hasSize(1);
        get(coTeacher, "/sessions/" + sessionId + "/results");

        // A teacher who only proctors this session may look at it, but grades are not theirs.
        get(helper, "/sessions/" + sessionId);
        denied(helper, HttpMethod.GET, "/sessions/" + sessionId + "/results", null);
        denied(helper, HttpMethod.POST, "/sessions/" + sessionId + "/transition", Map.of("targetStatus", "PAUSED"));
        denied(helper, HttpMethod.GET, "/reports/sessions/" + sessionId + "/exam", null);
        get(helper, "/reports/sessions/" + sessionId + "/proctoring");
        get(coTeacher, "/reports/sessions/" + sessionId + "/exam");
    }

    @Test
    void teacherWhoOnlyProctorsUsesTheAssignmentRightsAndCannotDecideTheOutcome() throws Exception {
        String sessionId = liveSession(teacher, publishExam(teacher, "IMMEDIATE"), student);
        Workspace ws = startAttempt(sessionId);
        String attemptPath = "/attempts/" + ws.attemptId();
        Map<String, Object> reason = Map.of("reason", "Xử lý tại phòng thi số 2");
        Map<String, Object> extend = Map.of("minutes", 5, "reason", "Mất điện trong phòng thi");

        User helper = createUser("gvh", "TEACHER");
        assign(sessionId, helper, "PROCTOR", false);
        JsonNode view = get(helper, "/sessions/" + sessionId + "/control");
        assertThat(view.get("canManage").asBoolean()).isFalse();
        assertThat(view.get("canExtendTime").asBoolean()).isFalse();
        denied(helper, HttpMethod.POST, attemptPath + "/extend-time", extend);
        denied(helper, HttpMethod.POST, attemptPath + "/pause", reason);
        for (String action : List.of("force-submit", "reset", "void", "reshuffle")) {
            denied(helper, HttpMethod.POST, attemptPath + "/" + action, action.equals("reset")
                    ? Map.of("voidOldAttempt", false, "reason", "Xử lý tại phòng thi số 2") : reason);
        }
        denied(helper, HttpMethod.POST, "/sessions/" + sessionId + "/students/" + student.id() + "/retake", reason);
        denied(helper, HttpMethod.POST, "/sessions/" + sessionId + "/students/" + student.id() + "/access",
                Map.of("action", "LOCK", "reason", "Xử lý tại phòng thi số 2"));
        assertThat(attempt(ws).getStatus()).isEqualTo("IN_PROGRESS");

        User delegated = createUser("gvd", "TEACHER");
        assign(sessionId, delegated, "PROCTOR", true);
        assertThat(get(delegated, "/sessions/" + sessionId + "/control").get("canPauseResume").asBoolean()).isTrue();
        post(delegated, attemptPath + "/extend-time", extend);
        post(delegated, attemptPath + "/pause", reason);
        assertThat(attempt(ws).getStatus()).isEqualTo("PAUSED");
        post(delegated, attemptPath + "/resume", reason);

        // Resuming is not a way around the reopen permission: a submitted paper stays submitted.
        submit(ws);
        expectError(delegated, HttpMethod.POST, attemptPath + "/resume", reason, 409, "INVALID_STATE_TRANSITION");
        assertThat(attempt(ws).getStatus()).isEqualTo("SUBMITTED");
    }

    @Test
    void changingAnAssignmentLeavesTheOldAndNewRightsInTheAuditLog() throws Exception {
        String sessionId = createSession(teacher, publishExam(teacher, "IMMEDIATE"), 30, 60, "SA" + suffix, student.id());
        User helper = createUser("gvh", "TEACHER");
        assign(sessionId, helper, "TEACHER", true);
        assign(sessionId, helper, "PROCTOR", false);

        List<Map<String, Object>> entries = jdbcTemplate.queryForList("""
                SELECT before_json->>'roleType' AS role_before, before_json->>'canExtendTime' AS extend_before,
                       after_json->>'roleType' AS role_after, after_json->>'canPauseResume' AS pause_after
                FROM audit_logs WHERE action_code = 'SESSION_ASSIGN_PROCTOR' AND entity_id = ? ORDER BY created_at""", sessionId);
        assertThat(entries).hasSize(2);
        assertThat(entries.get(0)).containsEntry("role_before", null).containsEntry("role_after", "TEACHER");
        assertThat(entries.get(1)).containsEntry("role_before", "TEACHER").containsEntry("extend_before", "true")
                .containsEntry("role_after", "PROCTOR").containsEntry("pause_after", "false");
    }

    @Test
    void anIncidentCanOnlyBeLinkedInsideItsOwnSession() throws Exception {
        Exam exam = publishExam(teacher, "IMMEDIATE");
        String sessionId = liveSession(teacher, exam, student);
        Workspace ws = startAttempt(sessionId);
        String otherSession = createSession(teacher, exam, -300, -60, "CB-" + suffix);

        Map<String, Object> incident = new HashMap<>(Map.of("incidentType", "NETWORK_LOSS", "severity", "LOW",
                "summary", "Mất mạng tại phòng thi", "attemptId", ws.attemptId()));
        incident.put("sessionId", otherSession);
        expectError(teacher, HttpMethod.POST, "/incidents", incident, 404, "RESOURCE_NOT_FOUND");
        incident.remove("attemptId");
        String foreignIncident = call(teacher, HttpMethod.POST, "/incidents", incident, 201).get("summary").get("id").asText();

        expectError(teacher, HttpMethod.POST, "/attempts/" + ws.attemptId() + "/extend-time",
                Map.of("minutes", 5, "reason", "Mất mạng năm phút", "incidentId", foreignIncident), 404, "RESOURCE_NOT_FOUND");
    }

    @Test
    void onlyStaffOfTheSessionMayApproveACheckIn() throws Exception {
        Exam exam = publishExam(teacher, "IMMEDIATE", true);
        String sessionId = liveSession(teacher, exam, student);
        String attemptId = enter(sessionId).get("attemptId").asText();
        Map<String, Object> body = Map.of("reason", "Đã đối chiếu thẻ sinh viên trực tiếp");

        denied(createUser("gtk", "PROCTOR"), HttpMethod.POST, "/attempts/" + attemptId + "/approve-checkin", body);

        User proctor = createUser("gt", "PROCTOR");
        assign(sessionId, proctor, "PROCTOR");
        assertThat(post(proctor, "/attempts/" + attemptId + "/approve-checkin", body).get("status").asText()).isEqualTo("READY");
    }

    // ------------------------------------------------------------------ schedule

    @Test
    void checkInAndStartFollowTheSessionSchedule() throws Exception {
        Exam exam = publishExam(teacher, "IMMEDIATE");
        String early = createSession(teacher, exam, 600, 1200, "CE-" + suffix);
        goLive(early);
        expectError(student, HttpMethod.POST, "/sessions/" + early + "/attempts/enter", null, 409, "SESSION_CHECKIN_NOT_OPEN");

        String waiting = createSession(teacher, exam, -300, 600, "CW-" + suffix);
        goLive(waiting);
        JsonNode state = enter(waiting);
        assertThat(state.get("status").asText()).isEqualTo("READY");
        assertThat(Instant.parse(state.get("sessionStartsAt").asText())).isAfter(Instant.now());
        String startPath = "/attempts/" + state.get("attemptId").asText() + "/start";
        expectError(student, HttpMethod.POST, startPath, Map.of(), 409, "SESSION_NOT_STARTED");

        jdbcTemplate.update("UPDATE exam_sessions SET starts_at = now() - interval '1 second' WHERE id = ?", UUID.fromString(waiting));
        assertThat(post(student, startPath, Map.of()).get("attempt").get("status").asText()).isEqualTo("IN_PROGRESS");
    }

    // ------------------------------------------------------------------ access lock

    @Test
    void lockedStudentIsStoppedImmediatelyAndContinuesWithTheSameAnswersAfterUnlock() throws Exception {
        Exam exam = publishExam(teacher, "IMMEDIATE");
        String sessionId = liveSession(teacher, exam, student);
        Workspace ws = startAttempt(sessionId);
        answer(ws, ws.q1(), ws.q1Right());

        setAccess(sessionId, "LOCK");
        assertThat(accessStatus(sessionId)).isEqualTo("LOCKED");
        String base = "/attempts/" + ws.attemptId();
        locked(HttpMethod.GET, base + "/workspace", null);
        locked(HttpMethod.POST, base + "/heartbeat", Map.of());
        locked(HttpMethod.PUT, base + "/answers", answerBody(ws.q2(), ws.q2Right()));
        locked(HttpMethod.POST, base + "/reconnect", Map.of());
        locked(HttpMethod.POST, base + "/submit", null);
        locked(HttpMethod.POST, "/sessions/" + sessionId + "/attempts/enter", null);

        setAccess(sessionId, "UNLOCK");
        assertThat(accessStatus(sessionId)).isEqualTo("ALLOWED");
        assertThat(get(student, base + "/workspace").get("attempt").get("attemptId").asText()).isEqualTo(ws.attemptId());
        answer(ws, ws.q2(), ws.q2Right());
        assertThat(submit(ws).get("finalScore").decimalValue()).isEqualByComparingTo("10");

        // A finished attempt is history: locking afterwards must not hide the receipt.
        setAccess(sessionId, "LOCK");
        get(student, base + "/receipt");
    }

    @Test
    void lockedAttemptIsStillCollectedWhenTimeRunsOut() throws Exception {
        String sessionId = liveSession(teacher, publishExam(teacher, "IMMEDIATE"), student);
        Workspace ws = startAttempt(sessionId);
        answer(ws, ws.q1(), ws.q1Right());
        setAccess(sessionId, "LOCK");

        expireDeadline(ws);
        attemptCommandService.processExpiredAttempts();

        assertThat(attempt(ws).getStatus()).isEqualTo("AUTO_SUBMITTED");
        assertThat(get(student, "/attempts/" + ws.attemptId() + "/receipt").get("finalScore").decimalValue()).isEqualByComparingTo("5");
    }

    @Test
    void unlockingGivesBackAGrantedRetake() throws Exception {
        String sessionId = liveSession(teacher, publishExam(teacher, "IMMEDIATE"), student);
        submit(startAttempt(sessionId));
        String studentPath = "/sessions/" + sessionId + "/students/" + student.id();
        Map<String, Object> retake = Map.of("reason", "Cho thi lại theo biên bản");
        post(teacher, studentPath + "/retake", retake);

        setAccess(sessionId, "LOCK");
        Map<String, Object> lockAgain = Map.of("action", "LOCK", "reason", "Đối chiếu danh tính tại phòng thi");
        expectError(teacher, HttpMethod.POST, studentPath + "/access", lockAgain, 409, "INVALID_STATE_TRANSITION");
        expectError(teacher, HttpMethod.POST, studentPath + "/retake", retake, 409, "INVALID_STATE_TRANSITION");

        setAccess(sessionId, "UNLOCK");
        assertThat(accessStatus(sessionId)).isEqualTo("RETAKE_GRANTED");
        assertThat(enter(sessionId).get("attemptNo").asInt()).isEqualTo(2);
        expectError(teacher, HttpMethod.POST, studentPath + "/access",
                Map.of("action", "UNLOCK", "reason", "Đối chiếu danh tính tại phòng thi"), 409, "INVALID_STATE_TRANSITION");
    }

    @Test
    void pausedStudentCanReconnectAfterTheOriginalDeadline() throws Exception {
        String sessionId = liveSession(teacher, publishExam(teacher, "IMMEDIATE"), student);
        Workspace ws = startAttempt(sessionId);
        Map<String, Object> reason = Map.of("reason", "Sự cố điện tại phòng thi");
        post(teacher, "/attempts/" + ws.attemptId() + "/pause", reason);
        jdbcTemplate.update("""
                UPDATE exam_attempts SET paused_at = now() - interval '10 minutes', deadline_at = now() - interval '5 minutes'
                WHERE id = ?""", UUID.fromString(ws.attemptId()));

        String reconnect = "/attempts/" + ws.attemptId() + "/reconnect";
        assertThat(post(student, reconnect, Map.of()).get("attempt").get("status").asText()).isEqualTo("PAUSED");

        post(teacher, "/attempts/" + ws.attemptId() + "/resume", reason);
        assertThat(post(student, reconnect, Map.of()).get("attempt").get("remainingSeconds").asLong()).isBetween(240L, 305L);
    }

    // ------------------------------------------------------------------ re-grading

    @Test
    void reopenedAttemptIsRegradedKeepsCorrectionsAndHidesTheOldScoreMeanwhile() throws Exception {
        Exam exam = publishExam(teacher, "IMMEDIATE");
        String sessionId = liveSession(teacher, exam, student);
        Workspace ws = startAttempt(sessionId);
        answer(ws, ws.q1(), ws.q1Wrong());
        answer(ws, ws.q2(), ws.q2Wrong());
        assertThat(submit(ws).get("finalScore").decimalValue()).isEqualByComparingTo("0");

        post(teacher, "/sessions/" + sessionId + "/results/recalculate", Map.of(
                "sourceQuestionId", exam.question2(), "adjustmentType", "AWARD_ALL", "reason", "Câu 2 sai đề, cộng điểm cả ca"));
        String receiptPath = "/attempts/" + ws.attemptId() + "/receipt";
        assertThat(get(student, receiptPath).get("finalScore").decimalValue()).isEqualByComparingTo("5");

        reopen(ws);
        JsonNode during = get(student, receiptPath);
        assertThat(during.get("scorePublished").asBoolean()).isFalse();
        assertThat(during.get("finalScore").isNull()).isTrue();
        assertThat(during.get("details")).isEmpty();
        // Publishing the session meanwhile must not leak it either.
        post(teacher, "/sessions/" + sessionId + "/results/publish", Map.of("reason", "Công bố điểm cả ca thi"));
        assertThat(get(student, receiptPath).get("details")).isEmpty();

        answer(ws, ws.q1(), ws.q1Right());
        JsonNode regraded = submit(ws);
        assertThat(regraded.get("finalScore").decimalValue()).isEqualByComparingTo("10");
        assertThat(regraded.get("scorePublished").asBoolean()).isTrue();
        assertThat(regraded.get("details")).hasSize(2);

        JsonNode row = get(teacher, "/sessions/" + sessionId + "/results").get("results").get(0);
        assertThat(row.get("rawScore").decimalValue()).isEqualByComparingTo("5");
        JsonNode latest = get(teacher, "/results/" + row.get("resultId").asText() + "/revisions").get(0);
        assertThat(latest.get("adjustmentType").asText()).isEqualTo("RESUBMISSION");
        assertThat(latest.get("previousScore").decimalValue()).isEqualByComparingTo("5");
        assertThat(latest.get("newScore").decimalValue()).isEqualByComparingTo("10");
        assertThat(latest.get("changedBy").asText()).isEqualTo(student.id());

        // Submitting twice returns the same receipt without another revision.
        submit(ws);
        assertThat(get(teacher, "/results/" + row.get("resultId").asText() + "/revisions")).hasSize(2);
    }

    @Test
    void reopenedAttemptThatTimesOutIsRegradedByTheServerAndStaysHiddenUntilPublished() throws Exception {
        String sessionId = liveSession(teacher, publishExam(teacher, "MANUAL_PUBLISH"), student);
        Workspace ws = startAttempt(sessionId);
        answer(ws, ws.q1(), ws.q1Right());
        submit(ws);
        post(teacher, "/sessions/" + sessionId + "/results/publish", Map.of("reason", "Công bố điểm cả ca thi"));

        reopen(ws);
        answer(ws, ws.q2(), ws.q2Right());
        expireDeadline(ws);
        attemptCommandService.processExpiredAttempts();

        JsonNode row = get(teacher, "/sessions/" + sessionId + "/results").get("results").get(0);
        assertThat(row.get("finalScore").decimalValue()).isEqualByComparingTo("10");
        assertThat(row.get("published").asBoolean()).isFalse();
        JsonNode latest = get(teacher, "/results/" + row.get("resultId").asText() + "/revisions").get(0);
        assertThat(latest.get("adjustmentType").asText()).isEqualTo("RESUBMISSION");
        assertThat(latest.get("changedBy").isNull()).isTrue();
        assertThat(get(student, "/attempts/" + ws.attemptId() + "/receipt").get("finalScore").isNull()).isTrue();
    }

    @Test
    void lateSubmissionGetsTheCorrectionsMadeBeforeIt() throws Exception {
        User late = createUser("svl", "STUDENT");
        Exam exam = publishExam(teacher, "IMMEDIATE");
        String sessionId = createSession(teacher, exam, -300, -60, "CA-" + suffix, student.id(), late.id());
        goLive(sessionId);

        submit(startAttempt(sessionId));
        post(teacher, "/sessions/" + sessionId + "/results/recalculate", Map.of(
                "sourceQuestionId", exam.question1(), "adjustmentType", "EXCLUDE_QUESTION", "reason", "Loại câu 1 vì in thiếu hình"));

        User first = student;
        student = late;
        Workspace ws = startAttempt(sessionId);
        answer(ws, ws.q1(), ws.q1Right());
        answer(ws, ws.q2(), ws.q2Right());
        JsonNode receipt = submit(ws);
        student = first;
        assertThat(receipt.get("finalScore").decimalValue()).isEqualByComparingTo("5");
        assertThat(receipt.get("maxScore").decimalValue()).isEqualByComparingTo("5");
    }

    @Test
    void correctionMadeBeforeAnyoneSubmitsStillCounts() throws Exception {
        Exam exam = publishExam(teacher, "IMMEDIATE");
        String sessionId = liveSession(teacher, exam, student);
        Workspace ws = startAttempt(sessionId);
        String wrongOption = jdbcTemplate.queryForObject(
                "SELECT source_option_id::text FROM exam_question_options WHERE id = ?", String.class, UUID.fromString(ws.q1Wrong()));
        String rightOption = jdbcTemplate.queryForObject(
                "SELECT source_option_id::text FROM exam_question_options WHERE id = ?", String.class, UUID.fromString(ws.q1Right()));

        JsonNode saved = post(teacher, "/sessions/" + sessionId + "/results/recalculate", Map.of(
                "sourceQuestionId", exam.question1(), "adjustmentType", "MULTI_CORRECT",
                "acceptedSourceOptionIds", List.of(rightOption, wrongOption), "reason", "Câu 1 có hai đáp án đúng"));
        assertThat(saved.get("affectedResults").asInt()).isZero();

        // An empty entry must be refused here; once stored it would break every later submission.
        Map<String, Object> withEmptyOption = new HashMap<>(Map.of("sourceQuestionId", exam.question2(),
                "adjustmentType", "MULTI_CORRECT", "reason", "Câu 2 có hai đáp án đúng"));
        withEmptyOption.put("acceptedSourceOptionIds", Collections.singletonList(null));
        expectError(teacher, HttpMethod.POST, "/sessions/" + sessionId + "/results/recalculate", withEmptyOption, 400, "VALIDATION_FAILED");

        answer(ws, ws.q1(), ws.q1Wrong());
        assertThat(submit(ws).get("finalScore").decimalValue()).isEqualByComparingTo("5");
    }

    /** Runs V7 and V8 over data written by the previous version, in a schema of its own. */
    @Test
    void upgradeKeepsOldLocksReversibleAndOldCorrections() throws Exception {
        String schema = "upgrade_" + suffix;
        // Its own connections: the rows below leave out their parents, so foreign keys must not be checked here only.
        HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
        FluentConfiguration flyway = Flyway.configure().dataSource(pool.getJdbcUrl(), pool.getUsername(), pool.getPassword())
                .initSql("SET session_replication_role = replica").schemas(schema).defaultSchema(schema)
                .locations("classpath:db/migration");
        try {
            flyway.target("6").load().migrate();
            inSchema(schema, """
                    INSERT INTO exam_session_students (id, session_id, student_id, access_status) VALUES
                      ('00000000-0000-0000-0000-0000000000a1', '00000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-0000000000b1', 'REMOVED'),
                      ('00000000-0000-0000-0000-0000000000a2', '00000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-0000000000b2', 'REMOVED'),
                      ('00000000-0000-0000-0000-0000000000a3', '00000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-0000000000b3', 'REMOVED'),
                      ('00000000-0000-0000-0000-0000000000a4', '00000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-0000000000b4', 'ALLOWED');
                    INSERT INTO audit_logs (action_code, entity_type, entity_id, before_json, created_at) VALUES
                      ('STUDENT_ACCESS_LOCK', 'EXAM_SESSION_STUDENT', '00000000-0000-0000-0000-0000000000a1', '{"accessStatus":"RETAKE_GRANTED"}', now() - interval '3 hours'),
                      ('STUDENT_ACCESS_LOCK', 'EXAM_SESSION_STUDENT', '00000000-0000-0000-0000-0000000000a2', '{"accessStatus":"ALLOWED"}', now() - interval '3 hours'),
                      ('STUDENT_ACCESS_UNLOCK', 'EXAM_SESSION_STUDENT', '00000000-0000-0000-0000-0000000000a2', '{"accessStatus":"REMOVED"}', now() - interval '2 hours'),
                      ('SESSION_REMOVE_STUDENT', 'EXAM_SESSION', '00000000-0000-0000-0000-000000000001', '{"studentId":"00000000-0000-0000-0000-0000000000b2"}', now() - interval '1 hour'),
                      ('SESSION_REMOVE_STUDENT', 'EXAM_SESSION', '00000000-0000-0000-0000-000000000001', '{"studentId":"00000000-0000-0000-0000-0000000000b3"}', now() - interval '1 hour'),
                      ('STUDENT_ACCESS_LOCK', 'EXAM_SESSION_STUDENT', '00000000-0000-0000-0000-0000000000a4', '{"accessStatus":"ALLOWED"}', now() - interval '3 hours'),
                      ('STUDENT_ACCESS_UNLOCK', 'EXAM_SESSION_STUDENT', '00000000-0000-0000-0000-0000000000a4', '{"accessStatus":"REMOVED"}', now() - interval '2 hours');
                    INSERT INTO questions (id, subject_id, question_type, difficulty, owner_id) VALUES
                      ('00000000-0000-0000-0000-0000000000c1', gen_random_uuid(), 'SINGLE_CHOICE', 'EASY', gen_random_uuid());
                    INSERT INTO exam_results (id, attempt_id, session_id, exam_version_id, student_id) VALUES
                      ('00000000-0000-0000-0000-0000000000d1', gen_random_uuid(), '00000000-0000-0000-0000-000000000001', gen_random_uuid(), gen_random_uuid()),
                      ('00000000-0000-0000-0000-0000000000d2', gen_random_uuid(), '00000000-0000-0000-0000-000000000001', gen_random_uuid(), gen_random_uuid());
                    INSERT INTO result_revisions (result_id, revision_no, previous_score, new_score, adjustment_type, reason, details_json, changed_by) VALUES
                      ('00000000-0000-0000-0000-0000000000d1', 2, 0, 5, 'AWARD_ALL', 'Câu in sai đề', '{"sourceQuestionId":"00000000-0000-0000-0000-0000000000c1"}', gen_random_uuid()),
                      ('00000000-0000-0000-0000-0000000000d2', 2, 0, 5, 'AWARD_ALL', 'Câu in sai đề', '{"sourceQuestionId":"00000000-0000-0000-0000-0000000000c1"}', gen_random_uuid());
                    """);

            flyway.target("7").load().migrate();

            assertThat(jdbcTemplate.queryForList("SELECT right(id::text, 2) || ' ' || access_status || ' ' || coalesce(status_before_lock, '-') FROM "
                    + schema + ".exam_session_students ORDER BY id", String.class))
                    .containsExactly("a1 LOCKED RETAKE_GRANTED", "a2 REMOVED -", "a3 REMOVED -", "a4 ALLOWED -");
            assertThat(jdbcTemplate.queryForList("SELECT adjustment_type FROM " + schema + ".session_grading_adjustments", String.class))
                    .containsExactly("AWARD_ALL");

            inSchema(schema, """
                    INSERT INTO exam_session_students (id, session_id, student_id, access_status, status_before_lock) VALUES
                      ('00000000-0000-0000-0000-0000000000a5', '00000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-0000000000b5', 'RETAKE_GRANTED', NULL),
                      ('00000000-0000-0000-0000-0000000000a6', '00000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-0000000000b6', 'RETAKE_GRANTED', NULL),
                      ('00000000-0000-0000-0000-0000000000a7', '00000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-0000000000b7', 'LOCKED', 'RETAKE_GRANTED');
                    INSERT INTO audit_logs (action_code, entity_type, entity_id, created_at) VALUES
                      ('SESSION_GRANT_RETAKE', 'EXAM_SESSION_STUDENT', '00000000-0000-0000-0000-0000000000a5', now() - interval '3 hours'),
                      ('SESSION_GRANT_RETAKE', 'EXAM_SESSION_STUDENT', '00000000-0000-0000-0000-0000000000a6', now() - interval '1 hour'),
                      ('SESSION_GRANT_RETAKE', 'EXAM_SESSION_STUDENT', '00000000-0000-0000-0000-0000000000a7', now() - interval '3 hours');
                    INSERT INTO exam_attempts (id, session_id, student_id, exam_version_id, attempt_no, status, paused_at, created_at) VALUES
                      ('00000000-0000-0000-0000-0000000000e5', '00000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-0000000000b5', gen_random_uuid(), 2, 'PAUSED', now() - interval '1 hour', now() - interval '2 hours'),
                      ('00000000-0000-0000-0000-0000000000e6', '00000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-0000000000b6', gen_random_uuid(), 1, 'PAUSED', now() - interval '1 hour', now() - interval '2 hours'),
                      ('00000000-0000-0000-0000-0000000000e7', '00000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-0000000000b7', gen_random_uuid(), 2, 'SUBMITTED', NULL, now() - interval '2 hours');
                    INSERT INTO attempt_interventions (attempt_id, session_id, action_type, reason, actor_id, created_at) VALUES
                      ('00000000-0000-0000-0000-0000000000e5', '00000000-0000-0000-0000-000000000002', 'PAUSE', 'Dừng riêng lần trước', gen_random_uuid(), now() - interval '90 minutes'),
                      ('00000000-0000-0000-0000-0000000000e6', '00000000-0000-0000-0000-000000000002', 'PAUSE', 'Dừng riêng thí sinh', gen_random_uuid(), now() - interval '1 hour');
                    """);

            flyway.target("8").load().migrate();

            assertThat(jdbcTemplate.queryForList("SELECT right(id::text, 2) || ' ' || access_status || ' ' || coalesce(status_before_lock, '-') FROM "
                    + schema + ".exam_session_students WHERE session_id = '00000000-0000-0000-0000-000000000002' ORDER BY id", String.class))
                    .containsExactly("a5 ALLOWED -", "a6 RETAKE_GRANTED -", "a7 LOCKED ALLOWED");
            assertThat(jdbcTemplate.queryForList("SELECT right(id::text, 2) || ' ' || paused_with_session FROM "
                    + schema + ".exam_attempts ORDER BY id", String.class))
                    .containsExactly("e5 true", "e6 false", "e7 false");
        } finally {
            jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    // ------------------------------------------------------------------ mid-exam face check

    @Test
    void midExamFaceCheckNeedsARealMatchAndClearsTheRequest() throws Exception {
        enrollFace();
        String sessionId = liveSession(teacher, publishExam(teacher, "IMMEDIATE"), student);
        Workspace ws = startAttempt(sessionId);

        // Without a pending request a running attempt cannot open a challenge.
        expectError(student, HttpMethod.POST, "/face/challenges", Map.of("attemptId", ws.attemptId()), 409, "INVALID_STATE_TRANSITION");

        requestReverify(ws);
        JsonNode beat = post(student, "/attempts/" + ws.attemptId() + "/heartbeat", Map.of());
        assertThat(beat.get("reverifyRequestedAt").isNull()).isFalse();
        assertThat(beat.get("reverifyReason").asText()).isEqualTo("Nghi có người ngồi thay");
        assertThat(controlRow(sessionId).get("reverifyRequestedAt").isNull()).isFalse();

        // Swapping the reference face now would defeat the check.
        expectError(student, HttpMethod.POST, "/face/profile/enroll",
                Map.of("consentAccepted", true, "imageBase64", IMAGE), 409, "FACE_PROFILE_LOCKED_DURING_EXAM");

        assertThat(verifyFace(ws, 5).get("decision").asText()).isNotEqualTo("VERIFIED");
        assertThat(attempt(ws).getReverifyRequestedAt()).isNotNull();

        JsonNode ok = verifyFace(ws, 0);
        assertThat(ok.get("decision").asText()).isEqualTo("VERIFIED");
        assertThat(ok.get("attemptStatus").asText()).isEqualTo("IN_PROGRESS");
        assertThat(attempt(ws).getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(attempt(ws).getReverifyRequestedAt()).isNull();
        assertThat(auditCount(ws, "ATTEMPT_REVERIFY_RESULT")).isEqualTo(1);
    }

    @Test
    void repeatedMismatchInformsTheTeacherButNeverStopsTheAttempt() throws Exception {
        enrollFace();
        String sessionId = liveSession(teacher, publishExam(teacher, "IMMEDIATE"), student);
        Workspace ws = startAttempt(sessionId);
        requestReverify(ws);

        JsonNode last = null;
        for (int i = 0; i < 10 && attempt(ws).getReverifyRequestedAt() != null; i++) {
            last = verifyFace(ws, 5);
        }
        assertThat(last).isNotNull();
        assertThat(last.get("decision").asText()).isEqualTo("MANUAL_REVIEW");
        assertThat(attempt(ws).getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(incidentCount(ws, "FACE_REPEATED_MISMATCH")).isEqualTo(1);
        answer(ws, ws.q1(), ws.q1Right());

        // A new request starts with a fresh set of tries.
        requestReverify(ws);
        assertThat(verifyFace(ws, 5).get("remainingRetries").asInt()).isPositive();
        assertThat(verifyFace(ws, 0).get("decision").asText()).isEqualTo("VERIFIED");
    }

    @Test
    void midExamFaceCheckFallsBackToAHumanWhenAiCannotDecide() throws Exception {
        String sessionId = liveSession(teacher, publishExam(teacher, "IMMEDIATE"), student);
        Workspace ws = startAttempt(sessionId);

        requestReverify(ws);
        expectError(student, HttpMethod.POST, "/face/challenges", Map.of("attemptId", ws.attemptId()), 409, "FACE_PROFILE_REQUIRED");
        assertThat(attempt(ws).getReverifyRequestedAt()).isNull();
        assertThat(attempt(ws).getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(incidentCount(ws, "FACE_REPEATED_MISMATCH")).isEqualTo(1);
    }

    @Test
    void aiOutageDuringTheMidExamCheckDoesNotStopTheAttempt() throws Exception {
        enrollFace();
        String sessionId = liveSession(teacher, publishExam(teacher, "IMMEDIATE"), student);
        Workspace ws = startAttempt(sessionId);
        requestReverify(ws);

        when(aiFaceClient.verifyLiveness(anyString(), anyList())).thenThrow(
                new AiServiceUnavailableException("Connection refused", 503, "AI_TIMEOUT_OR_NETWORK"));
        assertThat(sendFrames(ws).get("decision").asText()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(attempt(ws).getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(attempt(ws).getReverifyRequestedAt()).isNull();
        assertThat(incidentCount(ws, "AI_SERVICE_UNAVAILABLE")).isEqualTo(1);
    }

    @Test
    void unreadableFramesAreAFailedTryNotAnOutage() throws Exception {
        enrollFace();
        String sessionId = liveSession(teacher, publishExam(teacher, "IMMEDIATE"), student);
        Workspace ws = startAttempt(sessionId);
        requestReverify(ws);
        var unreadable = new AiServiceUnavailableException("Bad request", 400, "AI_HTTP_400");
        when(aiFaceClient.verifyLiveness(anyString(), anyList())).thenThrow(unreadable);
        when(aiFaceClient.analyzeFrame(anyString())).thenThrow(unreadable);

        JsonNode answer = sendFrames(ws);
        assertThat(answer.get("decision").asText()).isEqualTo("RETRY_REQUIRED");
        assertThat(answer.get("remainingRetries").asInt()).isPositive();
        assertThat(attempt(ws).getReverifyRequestedAt()).isNotNull();
        for (int i = 0; i < 10 && attempt(ws).getReverifyRequestedAt() != null; i++) {
            answer = sendFrames(ws);
        }
        assertThat(answer.get("decision").asText()).isEqualTo("MANUAL_REVIEW");
        assertThat(incidentCount(ws, "FACE_REPEATED_MISMATCH")).isEqualTo(1);
        assertThat(incidentCount(ws, "AI_SERVICE_UNAVAILABLE")).isZero();

        assertThat(post(student, "/proctoring/attempts/" + ws.attemptId() + "/ai-frame", Map.of("imageBase64", IMAGE)).get("status").asText())
                .isEqualTo("UNREADABLE_FRAME");
        assertThat(jdbcTemplate.queryForList("SELECT event_type FROM proctoring_events WHERE attempt_id = ? AND source = 'SYSTEM'",
                String.class, UUID.fromString(ws.attemptId()))).containsExactly("CAMERA_CAPTURE_FAILED");
    }

    @Test
    void staffCanCloseTheRequestAfterCheckingTheStudentInPerson() throws Exception {
        enrollFace();
        String sessionId = liveSession(teacher, publishExam(teacher, "IMMEDIATE"), student);
        Workspace ws = startAttempt(sessionId);
        String path = "/attempts/" + ws.attemptId() + "/confirm-identity";
        Map<String, Object> reason = Map.of("reason", "Đã đối chiếu thẻ sinh viên tại chỗ");
        expectError(teacher, HttpMethod.POST, path, reason, 409, "INVALID_STATE_TRANSITION");

        requestReverify(ws);
        denied(student, HttpMethod.POST, path, reason);
        denied(createUser("gvo", "TEACHER"), HttpMethod.POST, path, reason);
        assertThat(attempt(ws).getReverifyRequestedAt()).isNotNull();

        User proctor = createUser("gt", "PROCTOR");
        assign(sessionId, proctor, "PROCTOR", false);
        post(proctor, path, reason);
        assertThat(attempt(ws).getReverifyRequestedAt()).isNull();
        assertThat(attempt(ws).getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT actor_id::text || ' ' || reason FROM attempt_interventions WHERE attempt_id = ? AND action_type = 'CONFIRM_IDENTITY'",
                String.class, UUID.fromString(ws.attemptId()))).isEqualTo(proctor.id() + " Đã đối chiếu thẻ sinh viên tại chỗ");
        assertThat(auditCount(ws, "ATTEMPT_REVERIFY_RESULT")).isEqualTo(1);
    }

    @Test
    void anAttemptLeftPausedInAnOldSessionDoesNotBlockFaceEnrolment() throws Exception {
        String sessionId = liveSession(teacher, publishExam(teacher, "IMMEDIATE"), student);
        Workspace ws = startAttempt(sessionId);
        post(teacher, "/attempts/" + ws.attemptId() + "/pause", Map.of("reason", "Mất điện cả phòng thi"));
        expectError(student, HttpMethod.POST, "/face/profile/enroll", Map.of("consentAccepted", true, "imageBase64", IMAGE),
                409, "FACE_PROFILE_LOCKED_DURING_EXAM");

        // Just ended: the attempt can still be resumed, so the reference face stays locked.
        jdbcTemplate.update("UPDATE exam_sessions SET ends_at = now() - interval '1 minute' WHERE id = ?", UUID.fromString(sessionId));
        expectError(student, HttpMethod.POST, "/face/profile/enroll", Map.of("consentAccepted", true, "imageBase64", IMAGE),
                409, "FACE_PROFILE_LOCKED_DURING_EXAM");

        jdbcTemplate.update("UPDATE exam_sessions SET checkin_open_at = checkin_open_at - interval '2 days', "
                + "starts_at = starts_at - interval '2 days', ends_at = ends_at - interval '2 days' WHERE id = ?", UUID.fromString(sessionId));
        // The session is old, but the attempt was paused just now, as after a reopening.
        expectError(student, HttpMethod.POST, "/face/profile/enroll", Map.of("consentAccepted", true, "imageBase64", IMAGE),
                409, "FACE_PROFILE_LOCKED_DURING_EXAM");

        jdbcTemplate.update("UPDATE exam_attempts SET paused_at = paused_at - interval '2 days' WHERE id = ?", UUID.fromString(ws.attemptId()));
        enrollFace();
    }

    @Test
    void theSessionsOwnPaperCanBeReissuedAfterANewerVersionWasPublished() throws Exception {
        Exam exam = publishExam(teacher, "IMMEDIATE");
        String sessionId = liveSession(teacher, exam, student);
        Workspace ws = startAttempt(sessionId);
        created(teacher, "/exams/" + exam.examId() + "/versions", Map.of("refreshFromQuestionBank", false, "reason", "Sửa lỗi chính tả"));
        post(teacher, "/exams/" + exam.examId() + "/publish", Map.of("reason", "Phát hành bản sửa"));

        JsonNode reissued = post(teacher, "/attempts/" + ws.attemptId() + "/reissue-exam",
                Map.of("targetExamVersionId", exam.versionId(), "reason", "Máy thí sinh hỏng giữa giờ"));
        assertThat(reissued.get("newAttemptNo").asInt()).isEqualTo(2);
    }

    @Test
    void enteringTwiceAtTheSameMomentGivesTheSameAttempt() throws Exception {
        String sessionId = liveSession(teacher, publishExam(teacher, "IMMEDIATE"), student);
        Callable<JsonNode> entering = () -> enter(sessionId);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            Set<String> attemptIds = new HashSet<>();
            for (Future<JsonNode> entered : pool.invokeAll(Collections.nCopies(4, entering))) {
                attemptIds.add(entered.get().get("attemptId").asText());
            }
            assertThat(attemptIds).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void noAttemptStartsWhileTheSessionIsChangingItsStatus() throws Exception {
        String sessionId = liveSession(teacher, publishExam(teacher, "IMMEDIATE"), student);
        String attemptId = enter(sessionId).get("attemptId").asText();
        try (Connection closing = dataSource.getConnection()) {
            closing.setAutoCommit(false);
            try (var lock = closing.prepareStatement("SELECT pg_advisory_xact_lock(hashtextextended('session-status/' || ?, 0))")) {
                lock.setString(1, sessionId);
                lock.execute();
                expectError(student, HttpMethod.POST, "/attempts/" + attemptId + "/start", Map.of(), 409, "SESSION_NOT_OPEN");
            } finally {
                closing.rollback();
                closing.setAutoCommit(true);
            }
        }
        post(student, "/attempts/" + attemptId + "/start", Map.of());
        assertThat(attemptRepository.findById(UUID.fromString(attemptId)).orElseThrow().getStatus()).isEqualTo("IN_PROGRESS");

        post(teacher, "/sessions/" + sessionId + "/transition", Map.of("targetStatus", "CLOSED", "reason", "Kết thúc ca thi"));
        assertThat(attemptRepository.findById(UUID.fromString(attemptId)).orElseThrow().getStatus()).isEqualTo("AUTO_SUBMITTED");
    }

    // ------------------------------------------------------------------ retake, pause, reports

    @Test
    void oneRetakeGrantGivesOneMoreAttempt() throws Exception {
        String sessionId = liveSession(teacher, publishExam(teacher, "IMMEDIATE"), student);
        String enter = "/sessions/" + sessionId + "/attempts/enter";
        Map<String, String> reason = Map.of("reason", "Máy hỏng, hội đồng đồng ý cho thi lại");
        sitExam(student, sessionId, false, false);
        expectError(student, HttpMethod.POST, enter, null, 409, "ATTEMPT_ALREADY_SUBMITTED");
        assertThat(get(student, "/student/sessions").get(0).get("attemptAvailable").asBoolean()).isFalse();

        post(teacher, "/sessions/" + sessionId + "/students/" + student.id() + "/retake", reason);
        assertThat(get(student, "/student/sessions").get(0).get("attemptAvailable").asBoolean()).isTrue();
        sitExam(student, sessionId, true, true);
        assertThat(accessStatus(sessionId)).isEqualTo("ALLOWED");
        expectError(student, HttpMethod.POST, enter, null, 409, "ATTEMPT_ALREADY_SUBMITTED");

        // A second grant is a new decision and works again. Once the time is over it is not used up for nothing.
        post(teacher, "/sessions/" + sessionId + "/students/" + student.id() + "/retake", reason);
        jdbcTemplate.update("UPDATE exam_sessions SET ends_at = now() - interval '1 minute' WHERE id = ?", UUID.fromString(sessionId));
        assertThat(get(student, "/student/sessions").get(0).get("attemptAvailable").asBoolean()).isFalse();
        expectError(student, HttpMethod.POST, enter, null, 409, "SESSION_NOT_OPEN");
        assertThat(accessStatus(sessionId)).isEqualTo("RETAKE_GRANTED");
        jdbcTemplate.update("UPDATE exam_sessions SET ends_at = now() + interval '1 hour' WHERE id = ?", UUID.fromString(sessionId));
        String handedIn = get(student, "/student/sessions").get(0).get("latestAttemptId").asText();
        assertThat(enter(sessionId).get("attemptNo").asInt()).isEqualTo(3);
        assertThat(get(student, "/student/sessions").get(0).get("latestSubmittedAttemptId").asText()).isEqualTo(handedIn);
    }

    @Test
    void resumingTheSessionLeavesOutAStudentPausedOnTheirOwn() throws Exception {
        User other = createUser("svk", "STUDENT");
        User offline = createUser("svm", "STUDENT");
        String sessionId = createSession(teacher, publishExam(teacher, "IMMEDIATE"), -300, -60, "CA-" + suffix,
                student.id(), other.id(), offline.id());
        goLive(sessionId);
        String own = startAttempt(sessionId).attemptId();
        String others = post(other, "/sessions/" + sessionId + "/attempts/enter", null).get("attemptId").asText();
        post(other, "/attempts/" + others + "/start", Map.of());
        String offlines = post(offline, "/sessions/" + sessionId + "/attempts/enter", null).get("attemptId").asText();
        post(offline, "/attempts/" + offlines + "/start", Map.of());

        Map<String, String> reason = Map.of("reason", "Kiểm tra giấy tờ của thí sinh");
        post(teacher, "/attempts/" + own + "/pause", reason);
        jdbcTemplate.update("UPDATE exam_attempts SET status = 'INTERRUPTED' WHERE id = ?", UUID.fromString(offlines));
        post(teacher, "/sessions/" + sessionId + "/transition", Map.of("targetStatus", "PAUSED", "reason", "Mất điện phòng thi"));
        assertThat(statusOf(others)).isEqualTo("PAUSED");

        // Coming back online does not get around the pause.
        post(offline, "/attempts/" + offlines + "/reconnect", null);
        assertThat(statusOf(offlines)).isEqualTo("PAUSED");

        post(teacher, "/sessions/" + sessionId + "/transition", Map.of("targetStatus", "LIVE", "reason", "Đã có điện trở lại"));
        assertThat(statusOf(own)).isEqualTo("PAUSED");
        assertThat(statusOf(others)).isEqualTo("IN_PROGRESS");
        assertThat(statusOf(offlines)).isEqualTo("IN_PROGRESS");

        post(teacher, "/attempts/" + own + "/resume", reason);
        assertThat(statusOf(own)).isEqualTo("IN_PROGRESS");
    }

    @Test
    void aStudentLetContinueDuringThePauseIsNotStoppedByReloading() throws Exception {
        String sessionId = liveSession(teacher, publishExam(teacher, "IMMEDIATE"), student);
        Workspace ws = startAttempt(sessionId);
        Map<String, String> reason = Map.of("reason", "Kiểm tra giấy tờ của thí sinh");
        Map<String, String> pause = Map.of("targetStatus", "PAUSED", "reason", "Mất điện phòng thi");
        Map<String, String> goOn = Map.of("targetStatus", "LIVE", "reason", "Đã có điện trở lại");
        String attemptPath = "/attempts/" + ws.attemptId();

        post(teacher, "/sessions/" + sessionId + "/transition", pause);
        post(teacher, attemptPath + "/resume", reason);
        post(student, attemptPath + "/reconnect", null);
        assertThat(statusOf(ws.attemptId())).isEqualTo("IN_PROGRESS");
        post(teacher, "/sessions/" + sessionId + "/transition", goOn);

        // Handed in during a session pause, reopened, then paused on its own: the session no longer decides.
        post(teacher, "/sessions/" + sessionId + "/transition", pause);
        post(teacher, attemptPath + "/force-submit", reason);
        reopen(ws);
        post(teacher, attemptPath + "/pause", reason);
        post(teacher, "/sessions/" + sessionId + "/transition", goOn);
        assertThat(statusOf(ws.attemptId())).isEqualTo("PAUSED");
    }

    @Test
    void reportsCountOneValidAttemptPerStudentOverAllVariants() throws Exception {
        User second = createUser("svb", "STUDENT");
        User third = createUser("svc", "STUDENT");
        User voided = createUser("svd", "STUDENT");
        User absent = createUser("sve", "STUDENT");
        String sessionId = createSession(teacher, publishExam(teacher, "IMMEDIATE", false, 3), -300, -60, "CA-" + suffix,
                student.id(), second.id(), third.id(), voided.id(), absent.id());
        goLive(sessionId);
        sitExam(student, sessionId, false, false);
        post(teacher, "/sessions/" + sessionId + "/students/" + student.id() + "/retake", Map.of("reason", "Máy hỏng, cho thi lại"));
        sitExam(student, sessionId, true, true);
        sitExam(second, sessionId, true, false);
        sitExam(third, sessionId, false, false);
        String cancelled = sitExam(voided, sessionId, true, true);
        post(teacher, "/attempts/" + cancelled + "/void", Map.of("reason", "Vi phạm quy chế thi"));

        JsonNode report = get(teacher, "/reports/sessions/" + sessionId + "/exam");
        assertThat(List.of(report.get("registeredCount").asInt(), report.get("attendedCount").asInt(), report.get("submittedCount").asInt(),
                report.get("passCount").asInt(), report.get("failCount").asInt())).containsExactly(5, 4, 3, 2, 1);
        assertThat(report.get("meanScore").decimalValue()).isEqualByComparingTo("5");
        assertThat(report.get("questionStats")).hasSize(2);
        for (JsonNode question : report.get("questionStats")) {
            int right = question.get("content").asText().startsWith("Câu 1") ? 2 : 1;
            assertThat(question.get("answeredCount").asInt()).isEqualTo(3);
            assertThat(question.get("correctCount").asInt()).isEqualTo(right);
            for (JsonNode option : question.get("optionStats")) {
                assertThat(option.get("selectedCount").asInt()).isEqualTo(option.get("correct").asBoolean() ? right : 3 - right);
            }
        }
        assertThat(get(teacher, "/sessions/" + sessionId + "/results").get("averageScore").decimalValue()).isEqualByComparingTo("5");

        List<String> csv = new String(exportResults(sessionId, "CSV"), StandardCharsets.UTF_8).lines().toList();
        assertThat(csv.get(0)).contains("\"Họ và tên\"", "\"Điểm\"");
        assertThat(csv.stream().filter(line -> line.contains("\"sv_" + suffix + "\"")).toList()).singleElement().asString()
                .contains("\"2\",\"Đã nộp\",\"10\",\"10\",\"Đạt\"");
        assertThat(csv).anyMatch(line -> line.contains("svd_" + suffix) && line.contains("\"Đã hủy lượt\",\"\",\"\",\"\""));
        assertThat(csv).anyMatch(line -> line.contains("sve_" + suffix) && line.contains("\"Chưa vào thi\""));
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(exportResults(sessionId, "XLSX")))) {
            assertThat(workbook.getSheetAt(0).getLastRowNum()).isEqualTo(5);
            assertThat(workbook.getSheetAt(0).getRow(1).getCell(0).getNumericCellValue()).isEqualTo(1);
            assertThat(workbook.getSheet("Thông tin báo cáo").getRow(2).getCell(1).getStringCellValue()).isEqualToIgnoringCase("CA-" + suffix);
        }
        assertThat(csv).anyMatch(("\"Mã ca thi\",\"CA-" + suffix + "\"")::equalsIgnoreCase);

        // Taken off the list: who sat the exam still belongs to the report, who never came does not.
        call(teacher, HttpMethod.DELETE, "/sessions/" + sessionId + "/students/" + second.id(), null, 204);
        call(teacher, HttpMethod.DELETE, "/sessions/" + sessionId + "/students/" + absent.id(), null, 204);
        report = get(teacher, "/reports/sessions/" + sessionId + "/exam");
        assertThat(report.get("registeredCount").asInt()).isEqualTo(4);
        assertThat(report.get("completionRate").asDouble()).isEqualTo(75.0);
        assertThat(new String(exportResults(sessionId, "CSV"), StandardCharsets.UTF_8)).contains("svb_" + suffix).doesNotContain("sve_" + suffix);
    }

    // ------------------------------------------------------------------ accounts and requests

    @Test
    void aNewAccountOpensOnlyAfterItsOwnerReplacesThePassword() throws Exception {
        createAccount("moi_" + suffix, "TEACHER");
        Map<String, String> credentials = Map.of("username", "moi_" + suffix, "password", FIRST_PASSWORD);
        JsonNode first = call(null, HttpMethod.POST, "/auth/login", credentials, 200);
        User fresh = new User(first.get("user").get("id").asText(), first.get("accessToken").asText());
        assertThat(get(fresh, "/auth/me").get("mustChangePassword").asBoolean()).isTrue();
        expectError(fresh, HttpMethod.GET, "/sessions", null, 403, "PASSWORD_CHANGE_REQUIRED");
        // Refreshing the sign-in does not get around it.
        first = call(null, HttpMethod.POST, "/auth/refresh", Map.of("refreshToken", first.get("refreshToken").asText()), 200);
        fresh = new User(fresh.id(), first.get("accessToken").asText());
        expectError(fresh, HttpMethod.GET, "/sessions", null, 403, "PASSWORD_CHANGE_REQUIRED");

        expectError(fresh, HttpMethod.POST, "/auth/change-password",
                Map.of("currentPassword", FIRST_PASSWORD, "newPassword", FIRST_PASSWORD), 400, "PASSWORD_UNCHANGED");
        call(fresh, HttpMethod.POST, "/auth/change-password",
                Map.of("currentPassword", FIRST_PASSWORD, "newPassword", TestAccounts.OWN_PASSWORD), 204);
        first = call(null, HttpMethod.POST, "/auth/refresh", Map.of("refreshToken", first.get("refreshToken").asText()), 200);
        assertThat(first.get("user").get("mustChangePassword").asBoolean()).isFalse();
        get(new User(fresh.id(), first.get("accessToken").asText()), "/sessions");
    }

    @Test
    void lockoutFollowsTheSettingsAlsoForParallelGuesses() throws Exception {
        createAccount("khoa_" + suffix, "STUDENT");
        Map<String, String> guess = Map.of("username", "khoa_" + suffix, "password", "Sai@123456");
        String settings = "/admin/settings/auth.";
        call(admin, HttpMethod.PUT, settings + "max_failed_logins", Map.of("value", 3, "reason", "Siết đăng nhập kỳ thi"), 200);
        call(admin, HttpMethod.PUT, settings + "lockout_minutes", Map.of("value", 60, "reason", "Siết đăng nhập kỳ thi"), 200);
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            Callable<Integer> guessing = () -> mockMvc.perform(request(HttpMethod.POST, "/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(guess))).andReturn().getResponse().getStatus();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> answered : pool.invokeAll(Collections.nCopies(3, guessing))) {
                statuses.add(answered.get());
            }
            assertThat(statuses).containsExactlyInAnyOrder(401, 401, 423);
            Integer minutes = jdbcTemplate.queryForObject(
                    "SELECT round(extract(epoch FROM locked_until - now()) / 60)::int FROM users WHERE username = ?", Integer.class, "khoa_" + suffix);
            assertThat(minutes).isBetween(58, 60);
        } finally {
            pool.shutdownNow();
            call(admin, HttpMethod.PUT, settings + "max_failed_logins", Map.of("value", 5, "reason", "Trả về mặc định"), 200);
            call(admin, HttpMethod.PUT, settings + "lockout_minutes", Map.of("value", 15, "reason", "Trả về mặc định"), 200);
        }
    }

    @Test
    void anAccountDisabledDuringASignInStaysDisabled() throws Exception {
        createAccount("tat_" + suffix, "STUDENT");
        jdbcTemplate.update("UPDATE users SET failed_login_count = 4 WHERE username = ?", "tat_" + suffix);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection admins = dataSource.getConnection()) {
            admins.setAutoCommit(false);
            try (var disable = admins.prepareStatement("UPDATE users SET status = 'DISABLED', version = version + 1 WHERE username = ?")) {
                disable.setString(1, "tat_" + suffix);
                disable.execute();
                // The last allowed guess reads the account before the change is committed and then waits for the row.
                Future<Void> guess = pool.submit(() -> {
                    expectError(null, HttpMethod.POST, "/auth/login",
                            Map.of("username", "tat_" + suffix, "password", "Sai@123456"), 403, "AUTH_ACCOUNT_DISABLED");
                    return null;
                });
                for (int i = 0; i < 200 && !guess.isDone() && waitingForALock() == 0; i++) {
                    Thread.sleep(50);
                }
                assertThat(guess.isDone()).isFalse();
                admins.commit();
                guess.get();
            } finally {
                admins.rollback();
                admins.setAutoCommit(true);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM users WHERE username = ?", String.class, "tat_" + suffix)).isEqualTo("DISABLED");
    }

    @Test
    void faceProfileIsVisibleOnlyToStaffOfTheStudentsSessions() throws Exception {
        String path = "/face/profile/" + student.id();
        User proctor = createUser("gt", "PROCTOR");
        denied(proctor, HttpMethod.GET, path, null);
        denied(teacher, HttpMethod.GET, path, null);
        String sessionId = createSession(teacher, publishExam(teacher, "IMMEDIATE"), 3600, 3700, "CA-" + suffix);
        get(teacher, path);
        denied(proctor, HttpMethod.GET, path, null);
        assign(sessionId, proctor, "PROCTOR");
        get(proctor, path);
        get(admin, path);
    }

    @Test
    void unreadableRequestsAreTheCallersFault() throws Exception {
        String session = "/api/v1/sessions/" + UUID.randomUUID();
        expectRawError(request(HttpMethod.POST, "/api/v1/sessions").contentType(MediaType.APPLICATION_JSON).content("{\"code\": "), 400, "VALIDATION_FAILED");
        expectRawError(request(HttpMethod.POST, "/api/v1/sessions").contentType(MediaType.APPLICATION_JSON).content("{\"startsAt\": \"hôm nay\"}"), 400, "VALIDATION_FAILED");
        expectRawError(request(HttpMethod.GET, "/api/v1/sessions/khong-phai-ma"), 400, "VALIDATION_FAILED");
        expectRawError(request(HttpMethod.GET, "/api/v1/sessions").param("page", "abc"), 400, "VALIDATION_FAILED");
        expectRawError(multipart("/api/v1/questions/import").param("subjectId", UUID.randomUUID().toString()), 400, "VALIDATION_FAILED");
        expectRawError(request(HttpMethod.PATCH, session), 405, "METHOD_NOT_ALLOWED");
        expectRawError(request(HttpMethod.POST, "/api/v1/sessions").contentType(MediaType.TEXT_PLAIN).content("x"), 415, "UNSUPPORTED_MEDIA_TYPE");
    }

    // ------------------------------------------------------------------ fixtures

    private User login(String username, String password) throws Exception {
        JsonNode json = call(null, HttpMethod.POST, "/auth/login",
                Map.of("username", username, "password", password, "deviceFingerprint", "integrity-it"), 200);
        return new User(json.get("user").get("id").asText(), json.get("accessToken").asText());
    }

    private User createUser(String prefix, String role) throws Exception {
        String username = prefix + "_" + suffix;
        String id = createAccount(username, role);
        return new User(id, TestAccounts.firstSignIn(mockMvc, objectMapper, clientIp, username, FIRST_PASSWORD));
    }

    /** An account as the administrator hands it over: its owner has not signed in yet. */
    private String createAccount(String username, String role) throws Exception {
        return created(admin, "/users", Map.of(
                "username", username, "email", username + "@examguard.local", "fullName", "User " + username,
                "password", FIRST_PASSWORD, "roleCodes", List.of(role)));
    }

    private Exam publishExam(User owner, String releaseMode) throws Exception {
        return publishExam(owner, releaseMode, false);
    }

    private Exam publishExam(User owner, String releaseMode, boolean requireFace) throws Exception {
        return publishExam(owner, releaseMode, requireFace, 1);
    }

    /** With more than one variant, questions and options are shuffled. */
    private Exam publishExam(User owner, String releaseMode, boolean requireFace, int variants) throws Exception {
        String org = created(admin, "/organizations", Map.of("code", "O-" + suffix, "name", "Trường " + suffix));
        String dept = created(admin, "/departments", Map.of("organizationId", org, "code", "D-" + suffix, "name", "Khoa " + suffix));
        String subject = created(admin, "/subjects", Map.of("departmentId", dept, "code", "S-" + suffix, "name", "Môn " + suffix, "credits", 3));
        String policy = created(owner, "/exam-policies", Map.ofEntries(
                Map.entry("name", "Quy chế " + suffix),
                Map.entry("allowBackNavigation", true),
                Map.entry("allowReviewBeforeSubmit", true),
                Map.entry("requireFaceVerification", requireFace),
                Map.entry("requireLiveness", requireFace),
                Map.entry("enableContinuousAi", false),
                Map.entry("aiCheckIntervalSeconds", 45),
                Map.entry("enableBrowserMonitoring", true),
                Map.entry("requireFullscreen", false),
                Map.entry("allowReconnectResume", true),
                Map.entry("maxReconnectGraceSeconds", 300),
                Map.entry("autoSubmitOnTimeout", true),
                Map.entry("resultReleaseMode", releaseMode),
                Map.entry("captureEvidenceOnAlert", false)));
        String q1 = question(owner, subject, "Câu 1");
        String q2 = question(owner, subject, "Câu 2");
        String examId = created(owner, "/exams", Map.of(
                "subjectId", subject, "code", "EX-" + suffix, "title", "Đề " + suffix,
                "durationMinutes", 30, "passingScore", 5.0, "shuffleQuestions", variants > 1, "shuffleOptions", variants > 1,
                "variantCount", variants, "policyId", policy,
                "questionItems", List.of(Map.of("questionId", q1, "points", 5.0), Map.of("questionId", q2, "points", 5.0))));
        JsonNode published = post(owner, "/exams/" + examId + "/publish", Map.of("reason", "Phát hành đề kiểm thử"));
        return new Exam(examId, published.get("activeVersion").get("id").asText(), q1, q2);
    }

    private String question(User owner, String subjectId, String text) throws Exception {
        return created(owner, "/questions", Map.of(
                "subjectId", subjectId, "questionType", "SINGLE_CHOICE", "difficulty", "EASY", "points", 5.0,
                "contentText", text + " " + suffix,
                "options", List.of(Map.of("labelText", "Đúng", "correct", true), Map.of("labelText", "Sai", "correct", false))));
    }

    private Map<String, Object> sessionBody(Exam exam, List<String> studentIds, int checkinOffset, int startOffset, String code) {
        Instant now = Instant.now();
        return Map.of(
                "examVersionId", exam.versionId(), "code", code, "title", "Ca thi " + suffix,
                "checkinOpenAt", now.plusSeconds(checkinOffset).toString(),
                "startsAt", now.plusSeconds(startOffset).toString(),
                "endsAt", now.plusSeconds(7200).toString(),
                "durationMinutes", 30, "gracePeriodSeconds", 15, "maxAttempts", 1, "studentIds", studentIds);
    }

    private String createSession(User owner, Exam exam, int checkinOffset, int startOffset, String code, String... studentIds) throws Exception {
        List<String> ids = studentIds.length == 0 ? List.of(student.id()) : List.of(studentIds);
        return call(owner, HttpMethod.POST, "/sessions", sessionBody(exam, ids, checkinOffset, startOffset, code), 201)
                .get("summary").get("id").asText();
    }

    private void goLive(String sessionId) throws Exception {
        for (String status : List.of("SCHEDULED", "READY", "LIVE")) {
            post(teacher, "/sessions/" + sessionId + "/transition", Map.of("targetStatus", status));
        }
    }

    private String liveSession(User owner, Exam exam, User participant) throws Exception {
        String sessionId = createSession(owner, exam, -300, -60, "CA-" + suffix, participant.id());
        goLive(sessionId);
        return sessionId;
    }

    private void assign(String sessionId, User user, String roleType) throws Exception {
        assign(sessionId, user, roleType, true);
    }

    private void assign(String sessionId, User user, String roleType, boolean mayChangeTime) throws Exception {
        post(teacher, "/sessions/" + sessionId + "/proctors", Map.of(
                "userId", user.id(), "roleType", roleType, "canExtendTime", mayChangeTime, "canPauseResume", mayChangeTime));
    }

    /** Inserts bare rows: foreign keys are not checked inside this transaction. */
    private void inSchema(String schema, String sql) throws SQLException {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.execute("SET LOCAL session_replication_role = replica");
            statement.execute("SET LOCAL search_path TO " + schema);
            statement.execute(sql);
            connection.commit();
            connection.setAutoCommit(true);
        }
    }

    private JsonNode enter(String sessionId) throws Exception {
        return post(student, "/sessions/" + sessionId + "/attempts/enter", null);
    }

    private Workspace startAttempt(String sessionId) throws Exception {
        String attemptId = enter(sessionId).get("attemptId").asText();
        JsonNode questions = post(student, "/attempts/" + attemptId + "/start", Map.of()).get("questions");
        return new Workspace(attemptId,
                questions.get(0).get("examVersionQuestionId").asText(), optionId(questions, 0, 0), optionId(questions, 0, 1),
                questions.get(1).get("examVersionQuestionId").asText(), optionId(questions, 1, 0), optionId(questions, 1, 1));
    }

    /** Answers each question right or wrong and hands in; finds the options by their text because variants shuffle them. */
    private String sitExam(User who, String sessionId, boolean firstRight, boolean secondRight) throws Exception {
        String attemptId = post(who, "/sessions/" + sessionId + "/attempts/enter", null).get("attemptId").asText();
        for (JsonNode question : post(who, "/attempts/" + attemptId + "/start", Map.of()).get("questions")) {
            boolean right = question.get("content").asText().startsWith("Câu 1") ? firstRight : secondRight;
            for (JsonNode option : question.get("options")) {
                if (option.get("label").asText().equals(right ? "Đúng" : "Sai")) {
                    call(who, HttpMethod.PUT, "/attempts/" + attemptId + "/answers",
                            answerBody(question.get("examVersionQuestionId").asText(), option.get("optionId").asText()), 200);
                }
            }
        }
        post(who, "/attempts/" + attemptId + "/submit", null);
        return attemptId;
    }

    private int waitingForALock() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'", Integer.class);
        return count == null ? 0 : count;
    }

    private String statusOf(String attemptId) {
        return attemptRepository.findById(UUID.fromString(attemptId)).orElseThrow().getStatus();
    }

    private byte[] exportResults(String sessionId, String format) throws Exception {
        String export = post(teacher, "/reports/exports",
                Map.of("reportType", "EXAM_RESULTS", "format", format, "sessionId", sessionId)).get("id").asText();
        return mockMvc.perform(request(HttpMethod.GET, "/api/v1/reports/exports/" + export + "/download")
                .header("Authorization", "Bearer " + teacher.token())).andReturn().getResponse().getContentAsByteArray();
    }

    private static String optionId(JsonNode questions, int question, int option) {
        return questions.get(question).get("options").get(option).get("optionId").asText();
    }

    private Map<String, Object> answerBody(String questionId, String optionId) {
        return Map.of("examVersionQuestionId", questionId, "selectedOptionIds", List.of(optionId),
                "idempotencyKey", UUID.randomUUID().toString());
    }

    private void answer(Workspace ws, String questionId, String optionId) throws Exception {
        call(student, HttpMethod.PUT, "/attempts/" + ws.attemptId() + "/answers", answerBody(questionId, optionId), 200);
    }

    private JsonNode submit(Workspace ws) throws Exception {
        return post(student, "/attempts/" + ws.attemptId() + "/submit", null);
    }

    private void reopen(Workspace ws) throws Exception {
        post(admin, "/attempts/" + ws.attemptId() + "/reopen", Map.of("extraMinutes", 10, "reason", "Mở lại theo biên bản hội đồng thi"));
    }

    private void setAccess(String sessionId, String action) throws Exception {
        post(teacher, "/sessions/" + sessionId + "/students/" + student.id() + "/access",
                Map.of("action", action, "reason", "Đối chiếu danh tính tại phòng thi"));
    }

    private String accessStatus(String sessionId) {
        return jdbcTemplate.queryForObject(
                "SELECT access_status FROM exam_session_students WHERE session_id = ? AND student_id = ?",
                String.class, UUID.fromString(sessionId), UUID.fromString(student.id()));
    }

    private void expireDeadline(Workspace ws) {
        jdbcTemplate.update("UPDATE exam_attempts SET deadline_at = now() - interval '5 minutes' WHERE id = ?", UUID.fromString(ws.attemptId()));
    }

    private ExamAttemptEntity attempt(Workspace ws) {
        return attemptRepository.findById(UUID.fromString(ws.attemptId())).orElseThrow();
    }

    private JsonNode controlRow(String sessionId) throws Exception {
        return get(teacher, "/sessions/" + sessionId + "/control").get("students").get(0);
    }

    private int incidentCount(Workspace ws, String type) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM exam_incidents WHERE attempt_id = ? AND incident_type = ?",
                Integer.class, UUID.fromString(ws.attemptId()), type);
        return count == null ? 0 : count;
    }

    private int auditCount(Workspace ws, String action) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM audit_logs WHERE entity_id = ? AND action_code = ?", Integer.class, ws.attemptId(), action);
        return count == null ? 0 : count;
    }

    // ------------------------------------------------------------------ face helpers

    private static float[] faceVector(int person) {
        float[] v = new float[512];
        v[person] = 1.0f;
        return v;
    }

    private void enrollFace() throws Exception {
        when(aiFaceClient.enrollExtract(anyString())).thenReturn(new AiEnrollExtractResponse(
                "e-1", "ENROLL_EXTRACT", "OK", 1, GOOD_QUALITY, faceVector(0), "buffalo_s", "1.0.0", 100));
        post(student, "/face/profile/enroll", Map.of("consentAccepted", true, "imageBase64", IMAGE));
    }

    private void requestReverify(Workspace ws) throws Exception {
        post(teacher, "/attempts/" + ws.attemptId() + "/request-reverification", Map.of("reason", "Nghi có người ngồi thay"));
    }

    private JsonNode verifyFace(Workspace ws, int personInFrontOfTheCamera) throws Exception {
        when(aiFaceClient.verifyLiveness(anyString(), anyList())).thenReturn(new AiVerifyLivenessResponse(
                "v-1", "VERIFY_LIVENESS", "OK", true, 0.95, 1, GOOD_QUALITY, faceVector(personInFrontOfTheCamera), "buffalo_s", "1.0.0", 100));
        return sendFrames(ws);
    }

    private JsonNode sendFrames(Workspace ws) throws Exception {
        JsonNode challenge = post(student, "/face/challenges", Map.of("attemptId", ws.attemptId()));
        return post(student, "/face/verify", Map.of(
                "challengeId", challenge.get("challengeId").asText(), "nonce", challenge.get("nonce").asText(),
                "attemptId", ws.attemptId(), "framesBase64", List.of("f1", "f2", "f3", "f4", "f5", "f6")));
    }

    // ------------------------------------------------------------------ http helpers

    private JsonNode get(User user, String path) throws Exception {
        return call(user, HttpMethod.GET, path, null, 200);
    }

    private JsonNode post(User user, String path, Object body) throws Exception {
        return call(user, HttpMethod.POST, path, body, 200);
    }

    private String created(User user, String path, Object body) throws Exception {
        return call(user, HttpMethod.POST, path, body, 201).get("id").asText();
    }

    private void denied(User user, HttpMethod method, String path, Object body) throws Exception {
        expectError(user, method, path, body, 403, "ACCESS_DENIED");
    }

    private void locked(HttpMethod method, String path, Object body) throws Exception {
        expectError(student, method, path, body, 403, "SESSION_ACCESS_LOCKED");
    }

    private void expectError(User user, HttpMethod method, String path, Object body, int status, String code) throws Exception {
        assertThat(call(user, method, path, body, status).path("code").asText()).as("%s %s", method, path).isEqualTo(code);
    }

    private void expectRawError(MockHttpServletRequestBuilder req, int status, String code) throws Exception {
        MockHttpServletResponse res = mockMvc.perform(req.header("Authorization", "Bearer " + teacher.token())).andReturn().getResponse();
        String content = res.getContentAsString(StandardCharsets.UTF_8);
        assertThat(res.getStatus()).as(content).isEqualTo(status);
        assertThat(objectMapper.readTree(content).path("code").asText()).isEqualTo(code);
    }

    private JsonNode call(User user, HttpMethod method, String path, Object body, int expectedStatus) throws Exception {
        MockHttpServletRequestBuilder req = request(method, "/api/v1" + path).with(r -> {
            r.setRemoteAddr(clientIp);
            return r;
        });
        if (user != null) {
            req.header("Authorization", "Bearer " + user.token());
        }
        if (body != null) {
            req.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
        }
        MockHttpServletResponse res = mockMvc.perform(req).andReturn().getResponse();
        String content = res.getContentAsString(StandardCharsets.UTF_8);
        assertThat(res.getStatus()).as("%s %s -> %s", method, path, content).isEqualTo(expectedStatus);
        return content.isBlank() ? objectMapper.valueToTree(new HashMap<>()) : objectMapper.readTree(content);
    }
}
