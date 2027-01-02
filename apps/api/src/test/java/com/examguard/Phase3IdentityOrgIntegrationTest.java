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
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class Phase3IdentityOrgIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private JsonNode loginAs(String username, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "password", password,
                                "deviceFingerprint", "integration-test-device"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    @Test
    void fullIdentityRbacOrgAuditAndRefreshReuseFlow() throws Exception {
        // 1. Bootstrap ADMIN login + verify ADMIN does NOT have BIOMETRIC_RAW_READ
        JsonNode adminAuth = loginAs("admin", "Admin@123456");
        String adminToken = adminAuth.get("accessToken").asText();
        String adminRefresh1 = adminAuth.get("refreshToken").asText();
        String adminId = adminAuth.get("user").get("id").asText();

        assertThat(adminAuth.get("user").get("roles").toString()).contains("ADMIN");
        assertThat(adminAuth.get("user").get("permissions").toString()).doesNotContain("BIOMETRIC_RAW_READ");

        // 2. Refresh token rotation + REUSE ATTACK detection revoking entire family!
        MvcResult refreshRes = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", adminRefresh1))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode rotated = objectMapper.readTree(refreshRes.getResponse().getContentAsString());
        String adminRefresh2 = rotated.get("refreshToken").asText();
        String rotatedAccess = rotated.get("accessToken").asText();
        assertThat(adminRefresh2).isNotEqualTo(adminRefresh1);

        // Re-presenting revoked adminRefresh1 triggers family revocation
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", adminRefresh1))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_SESSION_EXPIRED"));

        // Now BOTH adminRefresh2 AND rotatedAccess from that compromised family must be rejected!
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", adminRefresh2))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + rotatedAccess))
                .andExpect(status().isUnauthorized());

        // Re-login cleanly as admin for remaining checks
        adminToken = loginAs("admin", "Admin@123456").get("accessToken").asText();

        // 3. Admin cannot disable self
        mockMvc.perform(patch("/api/v1/users/" + adminId + "/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "DISABLED", "reason", "Attempt self disable"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CANNOT_DISABLE_SELF"));

        // 4. Admin creates Teacher & Student
        MvcResult teacherCreate = mockMvc.perform(post("/api/v1/users")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "gv_linh",
                                "email", "linh.gv@examguard.local",
                                "password", "Teacher@123",
                                "fullName", "Đặng Thị Khánh Linh",
                                "studentOrStaffCode", "GV-001",
                                "roleCodes", List.of("TEACHER")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String teacherId = objectMapper.readTree(teacherCreate.getResponse().getContentAsString()).get("id").asText();

        MvcResult studentCreate = mockMvc.perform(post("/api/v1/users")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "sv_nguyen",
                                "email", "nguyen.sv@examguard.local",
                                "password", "Student@123",
                                "fullName", "Nguyễn Sĩ Hải Nguyên",
                                "studentOrStaffCode", "2311060397",
                                "roleCodes", List.of("STUDENT")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String studentId = objectMapper.readTree(studentCreate.getResponse().getContentAsString()).get("id").asText();

        // 5. RBAC & IDOR check: Student denied admin endpoints with 403 ACCESS_DENIED
        String studentToken = TestAccounts.firstSignIn(mockMvc, objectMapper, "127.0.0.1", "sv_nguyen", "Student@123");
        mockMvc.perform(get("/api/v1/users").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mockMvc.perform(get("/api/v1/roles").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mockMvc.perform(get("/api/v1/audit-logs").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        // 6. Lockout after 5 failed password attempts on a dedicated account
        mockMvc.perform(post("/api/v1/users")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "sv_locktest",
                                "email", "locktest@examguard.local",
                                "password", "Student@123",
                                "fullName", "Lock Test Student",
                                "roleCodes", List.of("STUDENT")
                        ))))
                .andExpect(status().isCreated());

        for (int i = 0; i < 4; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("username", "sv_locktest", "password", "WrongPass1"))))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("AUTH_INVALID_CREDENTIALS"));
        }
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("username", "sv_locktest", "password", "WrongPass1"))))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_LOCKED"));

        // 7. CSV Bulk User Import (1 valid row + 1 invalid row)
        String csv = "username,email,password,fullName,studentOrStaffCode,roleCode\n"
                + "sv_csv_01,sv01@examguard.local,Student@123,Sinh viên CSV 01,SVCSV01,STUDENT\n"
                + "ab,invalid-email,short,,SVCSV02,STUDENT\n";
        MockMultipartFile csvFile = new MockMultipartFile("file", "users.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/v1/users/import")
                        .file(csvFile)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRows").value(2))
                .andExpect(jsonPath("$.importedCount").value(1))
                .andExpect(jsonPath("$.skippedCount").value(1));

        // 8. Organization -> Department -> Term -> Subject -> Class -> Teacher & Student -> CSV Export -> Soft Archive
        String orgId = objectMapper.readTree(
                mockMvc.perform(post("/api/v1/organizations")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(Map.of("code", "HUNRE", "name", "ĐH Tài nguyên và Môi trường Hà Nội"))))
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString()
        ).get("id").asText();

        String deptId = objectMapper.readTree(
                mockMvc.perform(post("/api/v1/departments")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(Map.of("organizationId", orgId, "code", "CNTT", "name", "Khoa Công nghệ thông tin"))))
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString()
        ).get("id").asText();

        String termId = objectMapper.readTree(
                mockMvc.perform(post("/api/v1/academic-terms")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(Map.of(
                                        "organizationId", orgId, "code", "HK1-2627", "name", "Học kỳ 1 2026-2027",
                                        "startDate", "2026-09-01", "endDate", "2027-01-31"
                                ))))
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString()
        ).get("id").asText();

        String subjectId = objectMapper.readTree(
                mockMvc.perform(post("/api/v1/subjects")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(Map.of(
                                        "departmentId", deptId, "code", "CNPM", "name", "Công nghệ phần mềm", "credits", 3
                                ))))
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString()
        ).get("id").asText();

        String classId = objectMapper.readTree(
                mockMvc.perform(post("/api/v1/classes")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(Map.of(
                                        "departmentId", deptId, "subjectId", subjectId, "academicTermId", termId,
                                        "code", "DH13C1-CNPM", "name", "Lớp ĐH13C1 - CNPM"
                                ))))
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString()
        ).get("id").asText();

        mockMvc.perform(post("/api/v1/classes/" + classId + "/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("teacherId", teacherId, "roleInClass", "LEAD_TEACHER"))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/classes/" + classId + "/students")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("studentIds", List.of(studentId)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enrolledCount").value(1));

        MvcResult exportCsv = mockMvc.perform(get("/api/v1/classes/" + classId + "/students/export")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(exportCsv.getResponse().getContentAsString()).contains("sv_nguyen").contains("2311060397");

        mockMvc.perform(patch("/api/v1/classes/" + classId + "/archive")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Kết thúc học kỳ, chuyển lưu trữ"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));

        // 9. Verify Audit Logs captured actions with before/after & reuse event
        MvcResult auditRes = mockMvc.perform(get("/api/v1/audit-logs?size=50")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        String auditBody = auditRes.getResponse().getContentAsString();
        assertThat(auditBody).contains("AUTH_REFRESH_REUSE_DETECTED");
        assertThat(auditBody).contains("USER_CREATE");
        assertThat(auditBody).contains("CLASS_ARCHIVE");

        // 10. Verify SQL paginated search by role & duplicate studentOrStaffCode returns 409 DUPLICATE_RESOURCE
        mockMvc.perform(get("/api/v1/users?role=STUDENT&page=0&size=2")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.items.length()").value(2));

        mockMvc.perform(post("/api/v1/users")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "sv_dup_code",
                                "email", "dupcode@examguard.local",
                                "password", "Student@123",
                                "fullName", "Duplicate Code",
                                "studentOrStaffCode", "2311060397",
                                "roleCodes", List.of("STUDENT")
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_RESOURCE"));

        // 11. Forgot password sends email to Mailpit -> extract token -> reset password -> login with new password!
        mockMvc.perform(post("/api/v1/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", "nguyen.sv@examguard.local"))))
                .andExpect(status().isAccepted());

        String mailpitUrl = System.getenv().getOrDefault("MAILPIT_API_URL", "http://mailpit:8025");
        var rest = org.springframework.web.client.RestClient.create(mailpitUrl);
        JsonNode msgs = objectMapper.readTree(rest.get().uri("/api/v1/messages").retrieve().body(String.class));
        assertThat(msgs.get("messages").size()).isGreaterThanOrEqualTo(1);
        String msgId = msgs.get("messages").get(0).get("ID").asText();
        JsonNode msgDetail = objectMapper.readTree(rest.get().uri("/api/v1/message/" + msgId).retrieve().body(String.class));
        String mailText = msgDetail.get("Text").asText();
        String resetToken = mailText.substring(mailText.indexOf("token=") + 6).trim();

        mockMvc.perform(post("/api/v1/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", resetToken, "newPassword", "NewStudent@2026"))))
                .andExpect(status().isNoContent());

        // Login with new password succeeds!
        loginAs("sv_nguyen", "NewStudent@2026");
    }
}

