package com.examguard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class Phase4QuestionExamIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    // Minimal valid 1x1 PNG (67 bytes, valid PNG magic header + IHDR/IDAT/IEND)
    private static final byte[] VALID_PNG_BYTES = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="
    );

    private JsonNode loginAs(String username, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "password", password,
                                "deviceFingerprint", "phase4-it-device"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private String createUserAndLogin(String adminToken, String username, String role) throws Exception {
        mockMvc.perform(post("/api/v1/users")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", username + "@examguard.local",
                                "fullName", "GV " + username,
                                "password", "Teacher@123456",
                                "roleCodes", List.of(role)
                        ))))
                .andExpect(status().isCreated());
        return TestAccounts.firstSignIn(mockMvc, objectMapper, "127.0.0.1", username, "Teacher@123456");
    }

    private String createSubject(String adminToken, String suffix) throws Exception {
        MvcResult orgRes = mockMvc.perform(post("/api/v1/organizations")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "ORG-" + suffix,
                                "name", "Đại học Test " + suffix
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String orgId = objectMapper.readTree(orgRes.getResponse().getContentAsString()).get("id").asText();

        MvcResult deptRes = mockMvc.perform(post("/api/v1/departments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "organizationId", orgId,
                                "code", "DEPT-" + suffix,
                                "name", "Khoa CNTT " + suffix
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String deptId = objectMapper.readTree(deptRes.getResponse().getContentAsString()).get("id").asText();

        MvcResult subjRes = mockMvc.perform(post("/api/v1/subjects")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "departmentId", deptId,
                                "code", "SUBJ-" + suffix,
                                "name", "An toàn thông tin " + suffix,
                                "credits", 3
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(subjRes.getResponse().getContentAsString()).get("id").asText();
    }

    @Test
    void questionLifecycleVersioningScopeAndMinioImageValidation() throws Exception {
        String adminToken = loginAs("admin", "Admin@123456").get("accessToken").asText();
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        String subjectId = createSubject(adminToken, suffix);
        String teacherAToken = createUserAndLogin(adminToken, "gv_a_" + suffix.toLowerCase(), "TEACHER");
        String teacherBToken = createUserAndLogin(adminToken, "gv_b_" + suffix.toLowerCase(), "TEACHER");

        // 1. Category creation
        MvcResult catRes = mockMvc.perform(post("/api/v1/question-categories")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subjectId", subjectId,
                                "code", "CH1",
                                "name", "Chương 1: Mật mã học"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String categoryId = objectMapper.readTree(catRes.getResponse().getContentAsString()).get("id").asText();

        // 2. Create SINGLE_CHOICE question by Teacher A
        MvcResult qRes = mockMvc.perform(post("/api/v1/questions")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subjectId", subjectId,
                                "categoryId", categoryId,
                                "questionType", "SINGLE_CHOICE",
                                "difficulty", "MEDIUM",
                                "points", 2.0,
                                "contentText", "AES-256-GCM dùng độ dài khóa bao nhiêu bit?",
                                "explanationText", "AES-256 sử dụng khóa 256 bit.",
                                "options", List.of(
                                        Map.of("labelText", "128 bit", "correct", false),
                                        Map.of("labelText", "256 bit", "correct", true),
                                        Map.of("labelText", "512 bit", "correct", false)
                                ),
                                "tags", List.of("crypto", "aes")
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.currentVersionNo").value(1))
                .andReturn();
        String qId = objectMapper.readTree(qRes.getResponse().getContentAsString()).get("id").asText();

        // 3. Scope check: Teacher B CANNOT edit Teacher A's question (403 ACCESS_DENIED)
        mockMvc.perform(put("/api/v1/questions/" + qId)
                        .header("Authorization", "Bearer " + teacherBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "categoryId", categoryId,
                                "questionType", "SINGLE_CHOICE",
                                "difficulty", "HARD",
                                "points", 2.0,
                                "contentText", "Unauthorized hijack edit",
                                "options", List.of(
                                        Map.of("labelText", "A", "correct", true),
                                        Map.of("labelText", "B", "correct", false)
                                ),
                                "tags", List.of("crypto")
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        // 4. Teacher A updates question -> creates immutable v2
        mockMvc.perform(put("/api/v1/questions/" + qId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "categoryId", categoryId,
                                "questionType", "SINGLE_CHOICE",
                                "difficulty", "HARD",
                                "points", 2.5,
                                "contentText", "Chuẩn AES-256-GCM dùng khóa bao nhiêu bit?",
                                "explanationText", "256-bit key + 96-bit IV.",
                                "options", List.of(
                                        Map.of("labelText", "128 bit", "correct", false),
                                        Map.of("labelText", "256 bit", "correct", true),
                                        Map.of("labelText", "512 bit", "correct", false)
                                ),
                                "tags", List.of("crypto", "gcm")
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentVersionNo").value(2));

        // Verify version history retains v1 & v2
        mockMvc.perform(get("/api/v1/questions/" + qId + "/versions")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].versionNo").value(2))
                .andExpect(jsonPath("$[1].versionNo").value(1));

        // 5. MinIO image upload: valid PNG succeeds & downloads byte-for-byte
        MockMultipartFile validPng = new MockMultipartFile("file", "diagram.png", "image/png", VALID_PNG_BYTES);
        MvcResult attRes = mockMvc.perform(multipart("/api/v1/questions/" + qId + "/attachments")
                        .file(validPng)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mimeType").value("image/png"))
                .andReturn();
        String attachmentId = objectMapper.readTree(attRes.getResponse().getContentAsString()).get("id").asText();

        byte[] downloaded = mockMvc.perform(get("/api/v1/questions/attachments/" + attachmentId + "/content")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andReturn()
                .getResponse()
                .getContentAsByteArray();
        assertThat(downloaded).isEqualTo(VALID_PNG_BYTES);

        // 6. MinIO image upload: spoofed .exe / HTML claiming image/png rejected via magic bytes (400 INVALID_FILE_TYPE)
        MockMultipartFile spoofedExe = new MockMultipartFile(
                "file", "malware.exe", "image/png", "MZ\u0090\u0000<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/v1/questions/" + qId + "/attachments")
                        .file(spoofedExe)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_FILE_TYPE"));

        // 6b. Editing question text to v3 MUST preserve attached PNG image on v3!
        mockMvc.perform(put("/api/v1/questions/" + qId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "categoryId", categoryId,
                                "questionType", "SINGLE_CHOICE",
                                "difficulty", "HARD",
                                "points", 2.5,
                                "contentText", "Chuẩn AES-256-GCM (v3) dùng khóa bao nhiêu bit?",
                                "explanationText", "256-bit key + 96-bit IV.",
                                "options", List.of(
                                        Map.of("labelText", "128 bit", "correct", false),
                                        Map.of("labelText", "256 bit", "correct", true),
                                        Map.of("labelText", "512 bit", "correct", false)
                                ),
                                "tags", List.of("crypto", "gcm")
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentVersionNo").value(3))
                .andExpect(jsonPath("$.attachments.length()").value(1));

        // 7. Clone & Archive (soft archive with mandatory reason)
        mockMvc.perform(post("/api/v1/questions/" + qId + "/clone")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        mockMvc.perform(patch("/api/v1/questions/" + qId + "/archive")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Ngừng sử dụng câu hỏi cũ"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));
    }

    @Test
    void bulkImport500QuestionsWithMixedValidAndInvalidRows() throws Exception {
        String adminToken = loginAs("admin", "Admin@123456").get("accessToken").asText();
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        String subjectId = createSubject(adminToken, suffix);
        String teacherToken = createUserAndLogin(adminToken, "gv_imp_" + suffix.toLowerCase(), "TEACHER");

        StringBuilder csv = new StringBuilder();
        csv.append("content,question_type,difficulty,points,opt_a,opt_b,opt_c,opt_d,correct_indexes,explanation,tags\n");
        for (int i = 1; i <= 495; i++) {
            String diff = (i % 3 == 0) ? "HARD" : (i % 2 == 0 ? "MEDIUM" : "EASY");
            // Row 1 explicitly exercises RFC-4180 quoted commas inside Vietnamese question content!
            String content = (i == 1)
                    ? "\"Câu hỏi tự động số 1, có dấu phẩy trong nội dung, vẫn đọc chuẩn?\""
                    : ("Câu hỏi tự động số " + i);
            csv.append(content)
                    .append(",SINGLE_CHOICE,").append(diff).append(",1.0")
                    .append(",Đáp án A,Đáp án B,Đáp án C,Đáp án D,2,Giải thích ").append(i)
                    .append(",bulk;test\n");
        }
        // 5 intentionally invalid rows (invalid type, missing correct, bad difficulty, empty content, wrong TF count)
        csv.append("Câu lỗi loại,ESSAY,EASY,1.0,A,B,,,1,,\n");
        csv.append("Câu thiếu đáp án đúng,SINGLE_CHOICE,EASY,1.0,A,B,C,D,,,\n");
        csv.append("Câu sai độ khó,SINGLE_CHOICE,IMPOSSIBLE,1.0,A,B,,,1,,\n");
        csv.append(",SINGLE_CHOICE,EASY,1.0,A,B,,,1,,\n");
        csv.append("Câu đúng sai thừa lựa chọn,TRUE_FALSE,EASY,1.0,Đúng,Sai,Khác,,1,,\n");

        MockMultipartFile csvFile = new MockMultipartFile(
                "file", "500-questions.csv", "text/csv", csv.toString().getBytes(StandardCharsets.UTF_8)
        );

        long startMs = System.currentTimeMillis();
        MvcResult importRes = mockMvc.perform(multipart("/api/v1/questions/import")
                        .file(csvFile)
                        .param("subjectId", subjectId)
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRows").value(500))
                .andExpect(jsonPath("$.importedCount").value(495))
                .andExpect(jsonPath("$.skippedCount").value(5))
                .andReturn();
        long elapsedMs = System.currentTimeMillis() - startMs;
        JsonNode result = objectMapper.readTree(importRes.getResponse().getContentAsString());
        assertThat(result.get("errors").size()).isEqualTo(5);
        assertThat(elapsedMs).isLessThan(15_000L);

        // Verify CSV export works
        String exported = mockMvc.perform(get("/api/v1/questions/export")
                        .param("subjectId", subjectId)
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(exported).contains("Câu hỏi tự động số 1");
    }

    @Test
    void examBlueprintPublishImmutableSnapshotVersioningCompareAndStudentSafePreview() throws Exception {
        String adminToken = loginAs("admin", "Admin@123456").get("accessToken").asText();
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        String subjectId = createSubject(adminToken, suffix);
        String teacherToken = createUserAndLogin(adminToken, "gv_ex_" + suffix.toLowerCase(), "TEACHER");

        // 1. Seed 4 active questions (2 EASY, 2 MEDIUM)
        List<String> questionIds = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            String diff = i <= 2 ? "EASY" : "MEDIUM";
            MvcResult qr = mockMvc.perform(post("/api/v1/questions")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "subjectId", subjectId,
                                    "questionType", "SINGLE_CHOICE",
                                    "difficulty", diff,
                                    "points", 2.5,
                                    "contentText", "Nội dung gốc câu " + i,
                                    "explanationText", "Giải thích bí mật câu " + i,
                                    "options", List.of(
                                            Map.of("labelText", "Phương án gốc A" + i, "correct", true),
                                            Map.of("labelText", "Phương án gốc B" + i, "correct", false),
                                            Map.of("labelText", "Phương án gốc C" + i, "correct", false)
                                    ),
                                    "tags", List.of("exam-test")
                            ))))
                    .andExpect(status().isCreated())
                    .andReturn();
            questionIds.add(objectMapper.readTree(qr.getResponse().getContentAsString()).get("id").asText());
        }

        // 2. Fetch default policies
        MvcResult policiesRes = mockMvc.perform(get("/api/v1/exam-policies")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode policies = objectMapper.readTree(policiesRes.getResponse().getContentAsString());
        assertThat(policies.size()).isGreaterThanOrEqualTo(2);
        String policyId = policies.get(0).get("id").asText();

        // 3. Create Blueprint Template
        MvcResult tplRes = mockMvc.perform(post("/api/v1/exam-templates")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subjectId", subjectId,
                                "name", "Khung đề giữa kỳ " + suffix,
                                "defaultDurationMinutes", 45,
                                "rules", List.of(
                                        Map.of("difficulty", "EASY", "count", 2, "pointsEach", 2.0),
                                        Map.of("difficulty", "MEDIUM", "count", 1, "pointsEach", 3.0)
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String templateId = objectMapper.readTree(tplRes.getResponse().getContentAsString()).get("id").asText();

        // 4. Create Exam from Blueprint Template with 2 variants (M01, M02)
        MvcResult examRes = mockMvc.perform(post("/api/v1/exams")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subjectId", subjectId,
                                "code", "EX-" + suffix,
                                "title", "Đề thi giữa kỳ " + suffix,
                                "durationMinutes", 45,
                                "passingScore", 4.0,
                                "shuffleQuestions", true,
                                "shuffleOptions", true,
                                "variantCount", 2,
                                "policyId", policyId,
                                "templateId", templateId
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.activeVersion.versionNo").value(1))
                .andExpect(jsonPath("$.activeVersion.status").value("DRAFT"))
                .andExpect(jsonPath("$.questions.length()").value(3))
                .andReturn();
        JsonNode createdExam = objectMapper.readTree(examRes.getResponse().getContentAsString());
        String examId = createdExam.get("id").asText();
        String firstSourceQuestionId = createdExam.get("questions").get(0).get("sourceQuestionId").asText();
        String originalSnapshotContent = createdExam.get("questions").get(0).get("contentSnapshot").asText();

        // 5. Publish Exam v1 -> generates frozen variants M01 and M02
        mockMvc.perform(post("/api/v1/exams/" + examId + "/publish")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Chốt đề thi chính thức"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.activeVersion.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.variants.length()").value(2));

        // 6. Attempt direct PUT on PUBLISHED v1 -> MUST fail with 409 EXAM_ALREADY_PUBLISHED
        mockMvc.perform(put("/api/v1/exams/" + examId)
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Cố tình sửa đề đã phát hành",
                                "durationMinutes", 60,
                                "passingScore", 5.0,
                                "shuffleQuestions", true,
                                "shuffleOptions", true,
                                "variantCount", 2
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXAM_ALREADY_PUBLISHED"));

        // 7. IMMUTABILITY PROOF: Edit original source question content & flip correct answer AFTER v1 is published!
        mockMvc.perform(put("/api/v1/questions/" + firstSourceQuestionId)
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "questionType", "SINGLE_CHOICE",
                                "difficulty", "HARD",
                                "points", 5.0,
                                "contentText", "NỘI DUNG ĐÃ BỊ SỬA SAU KHI PHÁT HÀNH",
                                "explanationText", "Giải thích mới",
                                "options", List.of(
                                        Map.of("labelText", "Phương án mới X", "correct", false),
                                        Map.of("labelText", "Phương án mới Y", "correct", true)
                                ),
                                "tags", List.of("mutated")
                        ))))
                .andExpect(status().isOk());

        // Reload published v1 -> snapshot MUST be 100% unchanged!
        MvcResult v1AfterMutation = mockMvc.perform(get("/api/v1/exams/" + examId)
                        .param("versionNo", "1")
                        .param("variantCode", "M01")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode v1Json = objectMapper.readTree(v1AfterMutation.getResponse().getContentAsString());
        JsonNode v1Q0 = v1Json.get("questions").get(0);
        assertThat(v1Q0.get("contentSnapshot").asText()).isEqualTo(originalSnapshotContent);
        assertThat(v1Q0.get("contentSnapshot").asText()).doesNotContain("ĐÃ BỊ SỬA");
        assertThat(v1Q0.get("options").get(0).get("correct").asBoolean()).isTrue();

        // 8. Student-safe preview MUST physically omit isCorrect & explanationSnapshot
        String studentPreviewBody = mockMvc.perform(get("/api/v1/exams/" + examId + "/preview/student")
                        .param("versionNo", "1")
                        .param("variantCode", "M02")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.variantCode").value("M02"))
                .andExpect(jsonPath("$.questions.length()").value(3))
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(studentPreviewBody).doesNotContain("isCorrect");
        assertThat(studentPreviewBody).doesNotContain("\"correct\"");
        assertThat(studentPreviewBody).doesNotContain("explanation");
        assertThat(studentPreviewBody).doesNotContain("Giải thích bí mật");

        // 9. Create v2 DRAFT refreshing from question bank, change duration, and compare v1 vs v2
        mockMvc.perform(post("/api/v1/exams/" + examId + "/versions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "refreshFromQuestionBank", true,
                                "reason", "Cập nhật nội dung câu hỏi cho phiên bản 2"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.activeVersion.versionNo").value(2))
                .andExpect(jsonPath("$.activeVersion.status").value("DRAFT"));

        mockMvc.perform(put("/api/v1/exams/" + examId)
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Đề thi giữa kỳ " + suffix + " (v2)",
                                "durationMinutes", 60,
                                "passingScore", 4.5,
                                "shuffleQuestions", true,
                                "shuffleOptions", true,
                                "variantCount", 2
                        ))))
                .andExpect(status().isOk());

        MvcResult compareRes = mockMvc.perform(get("/api/v1/exams/" + examId + "/versions/compare")
                        .param("fromVersion", "1")
                        .param("toVersion", "2")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode diff = objectMapper.readTree(compareRes.getResponse().getContentAsString());
        assertThat(diff.get("metadataDiffs").toString()).contains("durationMinutes");
        assertThat(diff.get("questionDiffs").toString()).contains("MODIFIED");
    }
}
