# Phase 3 (Slice 1) — Identity, RBAC, Organization & Audit Nền tảng

- **Đối chiếu Master Spec v2:** §4 (4 Vai trò & Permission codes), §5.A, §5.B, §5.O (base), §10 (19 bảng `V1`), §11, §16.
- **Flyway Migration:** `V1__identity_org_audit.sql` (`users`, `user_profiles`, `roles`, `permissions`, `role_permissions`, `user_roles`, `user_permission_overrides`, `refresh_tokens`, `login_events`, `active_sessions`, `organizations`, `departments`, `academic_terms`, `subjects`, `classes`, `class_students`, `teacher_assignments`, `audit_logs`, `system_settings`).

---

## 1. Danh sách Thực hiện (`Done`)

### A. Database & Seed
- [x] Viết `V1__identity_org_audit.sql` đủ 19 bảng, khóa ngoại, unique constraints, indexes.
- [x] Viết seed dữ liệu chuẩn: 4 vai trò (`ADMIN`, `TEACHER`, `PROCTOR`, `STUDENT`), toàn bộ 36 Permission codes ở §4, gán quyền chuẩn (Teacher có quyền giám sát trong phạm vi ca phụ trách; Admin không mặc định có `BIOMETRIC_RAW_READ`), cấu hình `system_settings` mặc định và tài khoản admin khởi tạo qua biến môi trường (`BootstrapAdminRunner`).

### B. Backend (`apps/api`)
- [x] Module `auth`: Login (BCrypt 12), Access JWT ngắn hạn (15 phút), Refresh Token Rotation (lưu SHA-256 hash DB + phát hiện reuse hủy cả family + Redis revocation), Logout, Change Password, Forgot/Reset Password (SMTP/Mailpit), Rate-limit & Lockout (5 lần sai khóa 15 phút), ghi `login_events` và quản lý `active_sessions`.
- [x] Module `security` & `common`: Global Exception Handler + `RestAuthenticationEntryPoint` + `RestAccessDeniedHandler` trả chuẩn `{ code, traceId, timestamp, fieldErrors }`, CORS allowlist, `@PreAuthorize`, `AuditService` ghi `audit_logs` (before/after, actor, reason, traceId).
- [x] Module `users`, `roles`, `permissions`: CRUD/Disable user (không xóa cứng, chặn tự vô hiệu hóa), gán role (bắt buộc `reason`), permission overrides có thời hạn/phạm vi, import danh sách tài khoản CSV/XLSX (`Apache POI`) có trả báo cáo lỗi từng dòng.
- [x] Module `organization`: CRUD/Archive tổ chức, khoa, học kỳ, môn học, lớp học; phân công giảng viên (`teacher_assignments`); thêm/import/export CSV danh sách sinh viên vào lớp (`class_students`).
- [x] Module `audit`: API tra cứu `audit_logs` phân trang, lọc động qua `JpaSpecificationExecutor` theo actor/hành động/đối tượng/thời gian.

### C. Frontend (`apps/web`)
- [x] Route guard theo vai trò & permission (`ProtectedRoute`) + luồng tự động refresh token khi access token hết hạn.
- [x] Trang `/login`, `/forgot-password`, `/reset-password`, `/account` (đổi mật khẩu, xem/thu hồi phiên đang đăng nhập, lịch sử đăng nhập).
- [x] Trang Admin (`RoleShell`): `/admin/users` (bảng phẳng + drawer tạo + modal vai trò + `ConfirmActionDialog` vô hiệu hóa + import CSV/XLSX), `/admin/roles` (ma trận phân quyền), `/admin/organization` (tabs Đơn vị/Khoa/Học kỳ/Môn/Lớp + phân công GV/SV + lưu trữ), `/admin/audit-logs` (bảng + drawer xem Before/After).

---

## 2. Cổng Kiểm tra lại Sau khi Xong (`Re-Verified`)

- [x] **Backend Integration Tests (PostgreSQL 16 + Flyway V1 + Redis 7 + Mailpit):**
  - [x] Login thành công/sai mật khẩu, lockout sau 5 lần sai (`423 AUTH_ACCOUNT_LOCKED`), refresh token rotation và reuse attack detection hủy cả token family trên DB + Redis.
  - [x] Kiểm thử RBAC & IDOR: Student gọi `/users`, `/roles`, `/audit-logs` đều trả `403 ACCESS_DENIED`.
  - [x] Không hard-delete user/lớp; chặn tự disable chính mình (`CANNOT_DISABLE_SELF`); mọi thao tác nhạy cảm tạo đúng bản ghi `audit_logs` có before/after.
  - [x] Kiểm thử quên mật khẩu gửi email qua Mailpit trong Docker; toàn bộ 6/6 test pass (`BUILD SUCCESS`).
- [x] **E2E Playwright trên cụm Docker live (`http://localhost` — Chrome & Edge 2/2 PASS):**
  - [x] Admin đăng nhập sai (hiện tiếng Việt gọn không lỗi dev) → đăng nhập đúng → tạo tài khoản Student → kiểm tra Ma trận 4 vai trò (ADMIN không có `BIOMETRIC_RAW_READ`) → tạo Đơn vị → mở Drawer Audit Log xem Before/After → Đăng xuất → Student đăng nhập bị chặn tại `/admin/users`.
- [x] **Audit UI, Copy & Logs (`NR-03..05`):** Thẩm định trực tiếp 3 ảnh chụp màn hình thật — tối đa 3 khối/trang, `0px` radius, `PasswordLeak=False`, `JwtLeak=False`.

---

## 3. Biên bản Nghiệm thu Pha

- **Trạng thái Done:** `[x]`
- **Trạng thái Re-Verified:** `[x]`
- **Ngày hoàn tất:** `2026-12-27`
- **Commit Hash:** `phase3-identity-rbac-org`
- **Ghi chú:** Dùng `JpaSpecificationExecutor` cho `AuditLogRepository` tránh lỗi suy luận tham số `null` của PostgreSQL JDBC; test tích hợp chạy trực tiếp trên cụm `postgres-test` + `redis-test` + `mailpit-test` trong `docker-compose.test.yml`.

