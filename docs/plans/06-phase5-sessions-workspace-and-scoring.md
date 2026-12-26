# Phase 5 (Slice 3) — Ca thi, Không gian Làm bài, Autosave, Recovery & Chấm điểm

- **Đối chiếu Master Spec v2:** §5.E, §5.F, §5.G, §6, §7, §10 (13 bảng `V3`), §11.
- **Flyway Migration:** `V3__sessions_attempts_scoring.sql` (`exam_sessions`, `exam_session_students`, `exam_session_proctors`, `exam_session_policy_versions`, `exam_attempts`, `attempt_questions`, `student_answers`, `answer_history`, `attempt_snapshots`, `attempt_device_sessions`, `exam_results`, `exam_result_details`, `result_revisions`).

---

## 1. Danh sách Thực hiện (`Done`)

### A. Database
- [ ] Viết `V3__sessions_attempts_scoring.sql` đủ 13 bảng, unique `(attempt_id, exam_version_question_id)`, unique `answer_history.idempotency_key`, index `(session_id, status)`, `(student_id, session_id)`.

### B. Backend (`apps/api`)
- [ ] Module `exam_sessions`:
  - [ ] Tạo/sửa ca thi khóa vào 1 `exam_version` ở trạng thái `PUBLISHED`, lịch check-in/mở/đóng, duration, grace period, giới hạn attempt.
  - [ ] Gán thí sinh (`exam_session_students` từ lớp học hoặc danh sách), gán Teacher/Proctor (`exam_session_proctors`).
  - [ ] Enforce State Machine `ExamSession` (8 trạng thái); mọi thay đổi policy khi ca đang mở bắt buộc tạo `exam_session_policy_versions` + audit.
  - [ ] Chặn người không nằm trong danh sách thí sinh truy cập ca thi (`STUDENT_NOT_IN_SESSION`).
- [ ] Module `attempts` & `answers`:
  - [ ] Enforce State Machine `ExamAttempt` đầy đủ 13 trạng thái (§7) qua Command Service (client không gửi state tùy ý).
  - [ ] **Server-authoritative timer:** Khởi tạo `started_at`, `deadline_at`, heartbeat mỗi 15s trả `serverNow` + `remainingSeconds` + trạng thái attempt; Scheduled job auto-submit mỗi 10s dùng `FOR UPDATE SKIP LOCKED` bảo đảm idempotent.
  - [ ] **Autosave & Idempotency:** Lưu theo `(attempt_id, question_id, selected_option_ids)` (UUID thật, không dùng thứ tự hiển thị), kiểm tra `Idempotency-Key`, tăng `answer_version`, ghi append-only `answer_history`.
  - [ ] **Session & Network Recovery:** `POST /api/v1/attempts/{id}/reconnect` kiểm tra attempt còn hiệu lực, kiểm tra `attempt_device_sessions` (phát hiện duplicate device session), trả toàn bộ đáp án server-confirmed + timer hiện tại; đồng bộ hàng đợi pending theo `clientSequence`; nếu xung đột phiên bản trả `ANSWER_SYNC_CONFLICT` không ghi đè âm thầm.
  - [ ] **Submit Idempotent:** Tạo `attempt_snapshots` (`SUBMIT`/`AUTO_SUBMIT`), khóa chỉnh sửa đáp án sau khi nộp; double-click trả lại kết quả lần nộp đầu tiên không sinh bản ghi trùng.
- [ ] Module `scoring` & `results`:
  - [ ] Chấm điểm tự động theo snapshot `exam_version`, áp dụng chính sách làm tròn, sinh `exam_results` & `exam_result_details`.
  - [ ] Xử lý câu hỏi lỗi (`POST /api/v1/sessions/{id}/results/recalculate`): loại câu, chấp nhận nhiều đáp án, hoặc cộng điểm toàn ca → tính lại điểm sinh `result_revisions` + audit before/after.
  - [ ] Công bố điểm (`publish`) theo policy; Student chỉ xem được điểm/chi tiết khi đã được công bố.

### C. Frontend (`apps/web`)
- [ ] Teacher: `/teacher/sessions` (tạo ca, gán thí sinh/giám thị, đổi trạng thái ca) và `/teacher/results/:sessionId` (bảng điểm, nút công bố, hộp thoại điều chỉnh câu hỏi lỗi có lý do).
- [ ] Student:
  - [ ] `/student/sessions` (bảng ca thi gọn, không dashboard thừa).
  - [ ] `/student/attempts/:id` dùng **`ExamShell`** (không sidebar quản trị): Thanh trên 48px (tên bài, đồng hồ server, trạng thái **`Đã lưu lúc HH:mm:ss`** vs **`Chờ đồng bộ`**, nút Nộp bài có xác nhận) + Vùng câu hỏi + Lưới số câu & đánh dấu xem lại.
  - [ ] Offline pending queue (`IndexedDB`/local queue có giới hạn) tự đồng bộ lại ngay khi có mạng; thông báo mạng ngắn gọn theo `NR-05`.
  - [ ] `/student/attempts/:id/receipt`: Biên nhận nộp bài & kết quả (khi được phép xem).

---

## 2. Cổng Kiểm tra lại Sau khi Xong (`Re-Verified`)

- [ ] **Backend Integration Tests (Testcontainers):**
  - [ ] Kiểm thử toàn bộ chuyển trạng thái hợp lệ & từ chối chuyển trạng thái trái phép của `ExamSession` và `ExamAttempt`.
  - [ ] Kiểm thử idempotency của autosave (gửi trùng `Idempotency-Key` không tạo bản ghi `answer_history` trùng) và double-submit đồng thời (multi-thread).
  - [ ] Kiểm thử đồng hồ server: sửa clock máy client không kéo dài được hạn nộp; auto-submit job chạy đúng sau `deadline_at + grace_period`.
  - [ ] Kiểm thử `recalculate` khi câu hỏi lỗi sinh `result_revisions` + `audit_logs` chính xác.
  - [ ] Kiểm thử bảo mật: API làm bài của thí sinh không bao giờ trả `is_correct` hay `explanation`; thí sinh A không đọc/ghi được attempt của thí sinh B (`403`).
- [ ] **E2E Playwright (Chrome & Edge):**
  - [ ] Luồng hoàn chỉnh: Teacher mở ca → Student vào thi → chọn đáp án (thấy `Đã lưu`) → ngắt mạng (offline) → chọn tiếp đáp án (thấy `Chờ đồng bộ` + thông báo tiếng Việt gọn) → bật mạng lại (tự đồng bộ thành `Đã lưu`) → F5 reload giữ nguyên bài và đồng hồ → Nộp bài → Chấm điểm tự động khớp 100%.
- [ ] **Audit UI & Copy (`NR-03..05`):** Kiểm tra `ExamShell` sạch hoàn toàn, không xao nhãng, không bo tròn, không lỗi kiểu dev khi rớt mạng hay hết giờ.

---

## 3. Biên bản Nghiệm thu Pha

- **Trạng thái Done:** `[ ]`
- **Trạng thái Re-Verified:** `[ ]`
- **Ngày hoàn tất:** _—_
- **Commit Hash:** _—_
- **Ghi chú:** _—_

