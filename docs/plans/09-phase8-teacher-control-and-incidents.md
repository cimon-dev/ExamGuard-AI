# Phase 8 (Slice 6) — Teacher Exam Control Center, Incident Workflow & Notifications

- **Đối chiếu Master Spec v2:** §5.K, §5.L, §5.M, §6 (Extend, Reset, Replace, Recovery), §10 (10 bảng `V6`), §11.
- **Flyway Migration:** `V6__control_incidents_notifications.sql` (`attempt_extensions`, `attempt_interventions`, `exam_incidents`, `incident_events`, `incident_assignments`, `incident_actions`, `recovery_actions`, `notifications`, `report_exports`, `background_job_logs`).

---

## 1. Danh sách Thực hiện (`Done`)

### A. Database
- [x] Viết `V6__control_incidents_notifications.sql` đủ 10 bảng, khóa ngoại tới `exam_attempts`, `exam_sessions`, `evidence_assets`, `users`, index truy vấn theo `(session_id, status)`, `(recipient_id, is_read, created_at DESC)`.

### B. Backend (`apps/api`)
- [x] Module `teacher_control` (mọi thao tác nhạy cảm bắt buộc permission + scope + `reason` + transaction + `attempt_interventions` + `audit_logs` before/after + đẩy WebSocket):
  - [x] **Session Control Dashboard API:** Tổng hợp chính xác số lượng theo trạng thái (chưa bắt đầu, đang xác thực, đang thi, gián đoạn, đang kết nối lại, cảnh báo, sự cố mở, đã nộp, tự động nộp, cần xem xét) + bảng thí sinh chi tiết có lọc/tìm kiếm/phân trang.
  - [x] **Time Management:** Gia hạn giờ cho cá nhân / nhóm / toàn ca (`POST .../extend-time` lưu `attempt_extensions`), Pause/Resume (cộng dồn `accumulated_pause_seconds`), Force Submit.
  - [x] **Attempt Management & Recovery:** Xem snapshot & lịch sử trả lời, Restore snapshot, Reset Attempt (chuyển attempt cũ sang `RESET`/`VOIDED`, giữ nguyên toàn bộ lịch sử, tạo attempt mới nối `previous_attempt_id`), Void, Reopen (có quyền riêng `ATTEMPT_REOPEN`), Cấp thi lại (`RETAKE_GRANTED`).
  - [x] **Exam Configuration Control:** Reshuffle thứ tự câu/đáp án giữ nguyên mapping theo ID, Reissue đề cùng ngân hàng (version mới), Replace bằng đề khác (void attempt cũ tạo attempt mới — không sửa ngầm bài đang làm).
  - [x] **Proctoring Controls:** Gửi lệnh yêu cầu xác thực khuôn mặt / liveness lại (`request-reverification`), khóa/mở khóa truy cập, gửi tin nhắn hướng dẫn trực tiếp vào màn hình thi.
- [x] Module `incidents` & `recovery`:
  - [x] Tự động tạo incident từ sự kiện nghiêm trọng (mất mạng kéo dài, crash/duplicate device session, AI unavailable, mismatch lặp, lỗi đồng bộ bài) và cho phép tạo thủ công.
  - [x] Enforce vòng đời `OPEN → ACKNOWLEDGED → IN_PROGRESS → WAITING_* → RESOLVED → CLOSED (+ REOPENED)`.
  - [x] Phân công người xử lý (`incident_assignments`), ghi dòng sự kiện (`incident_events`), thực hiện và liên kết trực tiếp từng `recovery_actions` với incident & audit.
- [x] Module `notifications`:
  - [x] Thông báo In-app realtime qua WebSocket (`/user/queue/notifications`), đánh dấu đã đọc, danh sách thông báo.
  - [x] Kênh Email qua SMTP/Mailpit khi `SMTP_ENABLED=true` (phân ca thi, nhắc lịch, kết quả đã công bố, sự cố cần xử lý).

### C. Frontend (`apps/web`)
- [x] **`/teacher/sessions/:id/control` (Teacher Exam Control Center):**
  - [x] Khối 1: Thanh tóm tắt trạng thái 1 dòng dạng chữ phân cách bởi vạch dọc (KHÔNG dùng dàn KPI card) + nút thao tác toàn ca (`Tạm dừng ca`, `Gia hạn toàn ca`, `Đóng ca`).
  - [x] Khối 2: Thanh tìm kiếm/lọc 1 dòng + Bảng thí sinh trực tiếp (Trạng thái, Còn lại, Kết nối, Camera, AI, Cảnh báo/Sự cố, Thao tác).
  - [x] Khối 3 (Drawer chi tiết thí sinh): Tabs phẳng `Tổng quan` | `Bài làm` | `Dòng thời gian` | `Giám sát` | `Sự cố` | `Can thiệp` — mỗi hành động nhạy cảm mở `ConfirmActionDialog` nêu rõ hậu quả và yêu cầu nhập lý do.
- [x] **`/teacher/incidents`:** Bảng quản lý sự cố phẳng + Drawer phân công, ghi chú, thực thi khôi phục và đóng sự cố.
- [x] **Student Workspace nhận lệnh realtime:** Tự cập nhật đồng hồ ngay khi được gia hạn; khóa tạm màn hình khi bị Pause (kèm lý do ngắn); bật modal xác thực lại khi giám thị yêu cầu `reverification`; hiển thị thông báo ngắn từ giảng viên.
- [x] Trung tâm thông báo (biểu tượng chuông gọn trên Header kèm danh sách thả xuống phẳng).

---

## 2. Cổng Kiểm tra lại Sau khi Xong (`Re-Verified`)

- [x] **Backend Integration Tests (Testcontainers):**
  - [x] Kiểm thử toàn bộ các lệnh Control Center (`extend-time`, `pause`, `resume`, `force-submit`, `reset`, `void`, `reopen`, `reissue-exam`, `reshuffle`, `request-reverification`): thiếu `reason` → `400 VALIDATION_FAILED`; thiếu quyền → `403 ACCESS_DENIED`.
  - [x] Xác minh sau `reset`: attempt cũ giữ đủ `student_answers` & `attempt_snapshots`, trạng thái `RESET`/`VOIDED`; attempt mới có `previous_attempt_id` trỏ đúng về attempt cũ.
  - [x] Xác minh sau `reshuffle`: đáp án đã chọn trước đó vẫn khớp đúng `exam_version_question_id` & `option_id` (không bị lệch sang lựa chọn khác).
  - [x] Kiểm thử đầy đủ vòng đời Incident + liên kết `recovery_actions` + `audit_logs`.
- [x] **E2E Playwright (2 phiên trình duyệt song song: Teacher + Student):**
  - [x] Teacher gia hạn +5 phút → đồng hồ phía Student tăng ngay +5 phút không cần F5.
  - [x] Teacher bấm Tạm dừng → màn hình Student khóa tạm → Teacher bấm Tiếp tục → Student làm tiếp với `deadline_at` đã bù đúng thời gian dừng.
  - [x] Teacher bấm Yêu cầu xác thực lại → Student nhận thông báo và mở bước xác thực.
  - [x] Teacher xử lý 1 Incident từ `OPEN` đến `CLOSED` kèm hành động khôi phục.
- [x] **Audit UI & Copy (`NR-03..05`):** Control Center phải thật gọn, phẳng, dễ điều hành dưới áp lực phòng thi thật; hộp thoại xác nhận nêu rõ hậu quả bằng tiếng Việt ngắn gọn, không màu mè thừa.

---

## 3. Biên bản Nghiệm thu Pha

- **Trạng thái Done:** `[x]`
- **Trạng thái Re-Verified:** `[x]`
- **Ngày hoàn tất:** `2026-12-27`
- **Commit Hash:** `main` (xem `00-MASTER-TRACKER.md`)
- **Ghi chú:** Flyway `V6` hoàn thiện đủ 65/65 bảng; `Phase8ControlIncidentsNotificationsIntegrationTest` pass 100%; `pnpm typecheck`/`lint`/`test` xanh; Playwright E2E 2 phiên song song Teacher+Student pass 2/2 trên Chrome & Edge (hồi quy Phase 5 & 7 pass 4/4); kiểm duyệt ảnh chụp 1440px đạt chuẩn `NR-03..NR-05`.

