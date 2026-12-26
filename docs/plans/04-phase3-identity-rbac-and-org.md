# Phase 3 (Slice 1) — Identity, RBAC, Organization & Audit Nền tảng

- **Đối chiếu Master Spec v2:** §4 (4 Vai trò & Permission codes), §5.A, §5.B, §5.O (base), §10 (19 bảng `V1`), §11, §16.
- **Flyway Migration:** `V1__identity_org_audit.sql` (`users`, `user_profiles`, `roles`, `permissions`, `role_permissions`, `user_roles`, `user_permission_overrides`, `refresh_tokens`, `login_events`, `active_sessions`, `organizations`, `departments`, `academic_terms`, `subjects`, `classes`, `class_students`, `teacher_assignments`, `audit_logs`, `system_settings`).

---

## 1. Danh sách Thực hiện (`Done`)

### A. Database & Seed
- [ ] Viết `V1__identity_org_audit.sql` đủ 19 bảng, khóa ngoại, unique constraints, indexes.
- [ ] Viết seed dữ liệu chuẩn: 4 vai trò (`ADMIN`, `TEACHER`, `PROCTOR`, `STUDENT`), toàn bộ Permission codes ở §4, gán quyền chuẩn (Teacher có quyền giám sát trong phạm vi ca phụ trách; Admin không mặc định có `BIOMETRIC_RAW_READ`), cấu hình `system_settings` mặc định và tài khoản admin khởi tạo qua biến môi trường.

### B. Backend (`apps/api`)
- [ ] Module `auth`: Login (BCrypt/Argon2), Access JWT ngắn hạn (15 phút), Refresh Token Rotation (lưu hash DB + phát hiện reuse hủy cả family + Redis revocation), Logout, Change Password, Forgot/Reset Password (SMTP/Mailpit), Rate-limit & Lockout (Redis), ghi `login_events` và quản lý `active_sessions`.
- [ ] Module `security` & `common`: Global Exception Handler chuẩn `{ code, traceId, timestamp, fieldErrors }`, CORS allowlist, Security headers, `@PreAuthorize` + Scope Evaluator, `AuditService` ghi `audit_logs` (before/after, actor, reason, traceId).
- [ ] Module `users`, `roles`, `permissions`: CRUD/Disable user (không xóa cứng), gán role, permission overrides có thời hạn/phạm vi, import danh sách tài khoản CSV/XLSX có trả báo cáo lỗi từng dòng.
- [ ] Module `organization`, `classes`, `subjects`: CRUD/Archive tổ chức, khoa, học kỳ, môn học, lớp học; phân công giảng viên (`teacher_assignments`); thêm/import/export danh sách sinh viên vào lớp (`class_students`).
- [ ] Module `audit`: API tra cứu `audit_logs` phân trang, lọc theo actor/hành động/đối tượng/thời gian.

### C. Frontend (`apps/web`)
- [ ] Route guard theo vai trò & permission + luồng tự động refresh token khi access token hết hạn.
- [ ] Trang `/login`, `/forgot-password`, `/reset-password`, đổi mật khẩu cá nhân & xem phiên đang đăng nhập.
- [ ] Trang Admin: `/admin/users` (bảng phẳng + drawer tạo/sửa + import CSV/XLSX), `/admin/roles` (ma trận phân quyền), `/admin/organization` (tabs Khoa/Học kỳ/Môn/Lớp + gán GV/SV), `/admin/audit-logs` (bảng + drawer xem before/after).

---

## 2. Cổng Kiểm tra lại Sau khi Xong (`Re-Verified`)

- [ ] **Backend Integration Tests (Testcontainers PostgreSQL + Redis):**
  - [ ] Login thành công/sai mật khẩu, lockout sau N lần sai, refresh token rotation và reuse attack detection hủy cả token family.
  - [ ] Kiểm thử RBAC & IDOR: Student/Proctor/Teacher gọi API Admin đều trả `403 ACCESS_DENIED`.
  - [ ] Không hard-delete user/lớp đã phát sinh dữ liệu; mọi thao tác nhạy cảm tạo đúng bản ghi `audit_logs` có before/after.
  - [ ] Kiểm thử quên mật khẩu gửi email qua Mailpit trong Docker.
- [ ] **E2E Playwright:** Admin đăng nhập → tạo tài khoản Teacher/Student → gán quyền → tạo Khoa/Môn/Lớp → thêm sinh viên vào lớp → kiểm tra Audit Log hiển thị đúng.
- [ ] **Audit UI & Copy (`NR-03..05`):** Mở trình duyệt kiểm tra tất cả trang Phase 3 — tối đa 3 khối/trang, `0px` radius, sai mật khẩu/khóa tài khoản/lỗi import hiện câu tiếng Việt ngắn gọn, không lộ mật khẩu/token vào log server.

---

## 3. Biên bản Nghiệm thu Pha

- **Trạng thái Done:** `[ ]`
- **Trạng thái Re-Verified:** `[ ]`
- **Ngày hoàn tất:** _—_
- **Commit Hash:** _—_
- **Ghi chú:** _—_

