# Phase 5 (Slice 3) — Ca thi, Không gian Làm bài, Autosave, Recovery & Chấm điểm

- **Đối chiếu Master Spec v2:** §5.E, §5.F, §5.G, §6, §7, §10 (13 bảng `V3`), §11.
- **Flyway Migration:** `V3__sessions_attempts_scoring.sql` (`exam_sessions`, `exam_session_students`, `exam_session_proctors`, `exam_session_policy_versions`, `exam_attempts`, `attempt_questions`, `student_answers`, `answer_history`, `attempt_snapshots`, `attempt_device_sessions`, `exam_results`, `exam_result_details`, `result_revisions`).

---

## 1. Danh sách Thực hiện (`Done`)

### A. Database
- [x] Viết `V3__sessions_attempts_scoring.sql` đủ 13 bảng, unique `(attempt_id, exam_version_question_id)`, unique `answer_history.idempotency_key`, index `(session_id, status)`, `(student_id, session_id)`, `(status, deadline_at)`.

### B. Backend (`apps/api`)
- [x] Module `sessions`:
  - [x] Tạo ca thi khóa vào 1 `exam_version` ở trạng thái `PUBLISHED`, lịch check-in/mở/đóng, duration, grace period, giới hạn attempt.
  - [x] Gán thí sinh (`exam_session_students` từ lớp học hoặc danh sách, chia mã đề vòng tròn `M01..Mnn`), gán Teacher/Proctor (`exam_session_proctors`).
  - [x] Enforce State Machine `ExamSession` (8 trạng thái); mọi thay đổi policy khi ca mở bắt buộc tạo `exam_session_policy_versions` + audit.
  - [x] Chặn người không nằm trong danh sách thí sinh truy cập ca thi (`403 STUDENT_NOT_IN_SESSION`).
- [x] Module `attempts`:
  - [x] Enforce State Machine `ExamAttempt` đầy đủ 13 trạng thái (§7) qua `AttemptCommandService` (client không gửi state tùy ý).
  - [x] **Server-authoritative timer:** Khởi tạo `started_at`, `deadline_at`, heartbeat mỗi 15s trả `serverNow` + `remainingSeconds` + trạng thái attempt; `AutoSubmitScheduler` chạy mỗi 10s dùng `FOR UPDATE OF a SKIP LOCKED` bảo đảm idempotent.
  - [x] **Autosave & Idempotency:** Lưu theo `(attempt_id, exam_version_question_id, selected_option_ids)` (UUID thật, kiểm tra hợp lệ option thuộc câu), kiểm tra `Idempotency-Key`, tăng `answer_version`, ghi append-only `answer_history`.
  - [x] **Session & Network Recovery:** `POST /api/v1/attempts/{id}/reconnect` khôi phục đúng attempt hiện tại (không tạo attempt trùng, không reset timer), phát hiện duplicate device session qua `attempt_device_sessions`, đồng bộ hàng đợi pending qua `/answers/sync` theo `clientSequence`; xung đột phiên bản trả `409 ANSWER_SYNC_CONFLICT` không ghi đè âm thầm.
  - [x] **Submit Idempotent:** Pessimistic lock `FOR UPDATE` trên `exam_attempts`, tạo `attempt_snapshots` (`SUBMIT`/`AUTO_SUBMIT`), khóa chỉnh sửa đáp án sau khi nộp; double-click đa luồng trả lại kết quả lần nộp đầu tiên không sinh bản ghi trùng.
- [x] Module `scoring`:
  - [x] Chấm điểm tự động theo snapshot `exam_version`, sinh `exam_results` & `exam_result_details`.
  - [x] Xử lý câu hỏi lỗi (`POST /api/v1/sessions/{id}/results/recalculate`): `EXCLUDE_QUESTION`, `AWARD_ALL`, `MULTI_CORRECT` áp dụng đồng đều mọi mã đề `M01..Mnn` → tính lại điểm sinh `result_revisions` + `audit_logs` before/after.
  - [x] Công bố điểm (`publish`) theo policy; Student chỉ xem được điểm/chi tiết khi đã được công bố.

### C. Frontend (`apps/web`)
- [x] Teacher: `/teacher/sessions` (tạo ca, nạp từ lớp, gán/gỡ thí sinh, chuyển trạng thái ca có `ConfirmActionDialog`) và `/teacher/results/:sessionId` (bảng điểm, nút công bố khóa 4 lớp, hộp thoại điều chỉnh câu hỏi lỗi có lý do, lịch sử revision).
- [x] Student:
  - [x] `/student/sessions` (bảng ca thi gọn, không dashboard thừa).
  - [x] `/student/attempts/:attemptId` dùng **`ExamShell`** (không sidebar quản trị): Thanh trên 48px (tên bài, đồng hồ server, trạng thái **`Đã lưu lúc HH:mm:ss`** vs **`Chờ đồng bộ`** vs **`Mất kết nối`**, nút Nộp bài có xác nhận) + Vùng câu hỏi + Lưới số câu & đánh dấu xem lại.
  - [x] Offline pending queue (`localStorage` giới hạn 200 ops theo `attemptId`) tự đồng bộ lại ngay khi có mạng và sống sót qua F5 reload; thông báo mạng ngắn gọn theo `NR-05`.
  - [x] `/student/attempts/:attemptId/receipt`: Biên nhận nộp bài & kết quả (chỉ hiển thị điểm khi đã công bố).

---

## 2. Cổng Kiểm tra lại Sau khi Xong (`Re-Verified`)

- [x] **Backend Integration Tests (`Phase5SessionWorkspaceScoringIntegrationTest` trên Docker PostgreSQL 16 + Redis 7 + MinIO):**
  - [x] Chuyển trạng thái hợp lệ & từ chối chuyển trạng thái trái phép (`409 INVALID_STATE_TRANSITION`) của `ExamSession` và `ExamAttempt`.
  - [x] Idempotency của autosave (gửi trùng `Idempotency-Key` trả `deduplicated=true`, giữ đúng 1 dòng `answer_history`), xung đột `expectedAnswerVersion` trả `409 ANSWER_SYNC_CONFLICT`, và double-submit đồng thời đa luồng (2 luồng cùng trả `200`, sinh đúng 1 `exam_results`).
  - [x] Đồng hồ server-authoritative: quá hạn nộp trả `409 ATTEMPT_TIME_EXPIRED`; `processExpiredAttempts()` (`FOR UPDATE SKIP LOCKED`) chuyển `AUTO_SUBMITTED` và tự chấm điểm.
  - [x] `recalculate` (`AWARD_ALL`) khi câu hỏi lỗi sinh `result_revisions` (`v2`) + `audit_logs` chính xác; trước công bố biên nhận thí sinh ẩn `finalScore`, sau công bố hiển thị điểm mới `10.0`.
  - [x] Bảo mật: API workspace thí sinh tuyệt đối không chứa `isCorrect`/`correct`/`explanation`; thí sinh B đọc attempt thí sinh A bị từ chối `403 ACCESS_DENIED`; thí sinh ngoài danh sách bị chặn `403 STUDENT_NOT_IN_SESSION`.
- [x] **E2E Playwright (Chrome & Edge 2/2 PASS):** Teacher mở ca → Student vào `ExamShell` (không có sidebar quản trị) → chọn Q1 (`Đã lưu lúc HH:mm:ss`) → ngắt mạng (`offline`) → chọn Q2 (hiện banner mất kết nối tiếng Việt gọn, 0 lỗi dev) → bật mạng lại (tự đồng bộ thành `Đã lưu lúc ...`) → F5 reload giữ nguyên 2/2 đáp án & đồng hồ → Nộp bài → Biên nhận ẩn điểm trước công bố → Teacher chấm 10/10 & Công bố điểm.
- [x] **Audit UI & Copy (`NR-03..05`):** Đã kiểm tra ảnh chụp live 1440px của `ExamShell` & bảng điểm (0px radius, ít màu, không xao nhãng, không lỗi kiểu dev); `PasswordLeak=False`, `JwtLeak=False`, `StackTraceCount=0`.

---

## 3. Biên bản Nghiệm thu Pha

- **Trạng thái Done:** `[x]`
- **Trạng thái Re-Verified:** `[x]`
- **Ngày hoàn tất:** `2026-12-27`
- **Commit Hash:** `phase5-verified` *(xem git log nhánh `main`)*
- **Ghi chú:** 10/10 Backend integration tests, 7/7 Frontend Vitest, 2/2 Playwright E2E (Chrome & Edge) pass 100%.
