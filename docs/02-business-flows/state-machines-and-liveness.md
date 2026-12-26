# State Machines, Server Timer, Autosave & Giao thức Liveness / Proctoring

Đối chiếu: `ExamGuard_AI_Master_Specification_v2.md` (§5.E–§5.L, §6, §7, §8, §9).

---

## 1. State Machine — `ExamSession` (8 trạng thái)

| Trạng thái hiện tại | Hành động (Command) | Trạng thái mới | Actor được phép | Ràng buộc bắt buộc |
|---|---|---|---|---|
| `DRAFT` | `schedule` | `SCHEDULED` | Teacher / Admin | Đã khóa vào 1 `exam_version` ở trạng thái `PUBLISHED`, thời gian hợp lệ |
| `SCHEDULED` | `mark_ready` | `READY` | System / Teacher | Đã đến cửa sổ check-in (`checkin_open_at`) |
| `READY` | `open_live` | `LIVE` | System / Teacher | Đến `starts_at` hoặc giáo viên mở ca thủ công |
| `LIVE` | `pause_session` | `PAUSED` | Teacher / Admin | Bắt buộc có `reason` + audit; tạm dừng đồng hồ toàn bộ attempt `IN_PROGRESS` |
| `PAUSED` | `resume_session` | `LIVE` | Teacher / Admin | Cộng dồn `accumulated_pause_seconds`, đẩy deadline mới qua WebSocket |
| `LIVE` / `PAUSED` | `close_session` | `CLOSED` | System / Teacher | Trigger auto-submit cho các attempt còn chạy sau grace period; attempt `NOT_STARTED` → `EXPIRED` |
| `DRAFT` / `SCHEDULED` / `READY` | `cancel_session` | `CANCELLED` | Teacher / Admin | Bắt buộc `reason` + audit; chỉ hủy khi chưa có bài đã nộp |
| `CLOSED` / `CANCELLED` | `archive_session` | `ARCHIVED` | Teacher / Admin | Đóng băng chỉ đọc |

---

## 2. State Machine — `ExamAttempt` (Đủ 13 trạng thái theo §7)

Backend là nơi duy nhất thực thi chuyển trạng thái thông qua Command Service (client không bao giờ gửi tên state tùy ý).

| Từ trạng thái | Command | Sang trạng thái | Actor | Điều kiện & Hậu quả |
|---|---|---|---|---|
| `NOT_STARTED` | `check_in` | `AUTHENTICATING` | Student | Trong khung giờ check-in, thuộc danh sách ca thi |
| `NOT_STARTED` | `expire_unstarted` | `EXPIRED` | System | Ca thi đã `CLOSED` mà thí sinh chưa vào thi |
| `AUTHENTICATING` | `verify_success` | `READY` | System (Backend) | Qua kiểm tra thiết bị + Face Verification + Liveness (hoặc policy không yêu cầu AI) |
| `AUTHENTICATING` | `flag_manual_review` | `REQUIRES_REVIEW` | System / Proctor | Quá số lần retry hoặc `AI_SERVICE_UNAVAILABLE` |
| `READY` | `start_attempt` | `IN_PROGRESS` | Student | Khởi tạo `started_at = now()`, `deadline_at = min(started_at + duration, session.ends_at)`, snapshot `attempt_questions` |
| `IN_PROGRESS` | `mark_interrupted` | `INTERRUPTED` | System / Client Beacon | Mất heartbeat vượt ngưỡng, mất mạng hoặc camera track ended |
| `INTERRUPTED` | `begin_reconnect` | `RECONNECTING` | Student | Re-login / kết nối lại khi attempt còn hạn |
| `RECONNECTING` | `complete_reconnect` | `IN_PROGRESS` | System (Backend) | Xác thực device policy + re-verify (nếu policy bật); trả toàn bộ đáp án server-confirmed & timer hiện tại |
| `IN_PROGRESS` | `pause_attempt` | `PAUSED` | Teacher / Proctor* | Bắt buộc `reason` + audit; ghi `paused_at = now()`, đẩy WS khóa màn hình làm bài |
| `PAUSED` | `resume_attempt` | `IN_PROGRESS` | Teacher / Proctor* | Cộng `now - paused_at` vào `accumulated_pause_seconds`, cộng thêm vào `deadline_at`, đẩy WS mở lại |
| `IN_PROGRESS` | `flag_review` | `REQUIRES_REVIEW` | System / Proctor | Tín hiệu nghiêm trọng lặp lại theo ngưỡng policy |
| `REQUIRES_REVIEW` | `approve_resume` | `IN_PROGRESS` | Teacher / Proctor | Bắt buộc ghi nhận xét review + audit |
| `IN_PROGRESS` | `submit` | `SUBMITTED` | Student | Idempotent theo `Idempotency-Key`; tạo `attempt_snapshots`, khóa chỉnh sửa đáp án, kích hoạt Auto-Scoring |
| `IN_PROGRESS` / `INTERRUPTED` / `RECONNECTING` | `auto_submit` | `AUTO_SUBMITTED` | System / Teacher (`force_submit`) | Hết `deadline_at + grace_period` hoặc Teacher force submit (bắt buộc `reason`) |
| `IN_PROGRESS` / `PAUSED` / `REQUIRES_REVIEW` / `INTERRUPTED` | `reset_attempt` | `RESET` | Teacher | Attempt cũ chuyển `RESET` (hoặc `VOIDED` theo lựa chọn), giữ nguyên lịch sử; tạo attempt mới liên kết `previous_attempt_id` + audit |
| `IN_PROGRESS` / `PAUSED` / `REQUIRES_REVIEW` / `SUBMITTED` / `AUTO_SUBMITTED` | `void_attempt` | `VOIDED` | Teacher / Admin | Hủy hiệu lực kết quả, bắt buộc xác nhận + `reason` + audit; không xóa dữ liệu |
| `SUBMITTED` / `AUTO_SUBMITTED` | `reopen_attempt` | `IN_PROGRESS` | Teacher (có quyền `ATTEMPT_REOPEN`) | Bắt buộc `reason` + đặt `deadline_at` mới + audit |

*\*Proctor chỉ được Pause/Resume/Extend khi được gán quyền cụ thể.*

---

## 3. State Machine — `ExamIncident` (Theo §5.L)

`OPEN` → `ACKNOWLEDGED` → `IN_PROGRESS` → (`WAITING_STUDENT` | `WAITING_TEACHER` | `WAITING_SYSTEM`) → `RESOLVED` → `CLOSED` (và hỗ trợ `CLOSED` → `REOPENED` → `IN_PROGRESS` có ghi lý do + audit).

---

## 4. Đồng hồ Server-Authoritative & Autosave Idempotency

### 4.1. Công thức tính giờ phía Server
- Lưu trong `exam_attempts`: `started_at`, `deadline_at`, `paused_at`, `accumulated_pause_seconds`, `extended_seconds`.
- Khi attempt ở `IN_PROGRESS`: `remainingSeconds = max(0, epoch(deadline_at) - epoch(serverNow))`.
- Khi `extend_time(minutes)`: cập nhật `deadline_at = deadline_at + minutes`, `extended_seconds += minutes * 60`, lưu bản ghi `attempt_extensions` (old/new deadline, reason, actor), bắn WS `TIMER_UPDATED`.
- Client chỉ hiển thị bộ đếm lùi tính từ `serverNow` lệch hiệu chỉnh (`offset = serverTime - clientTime`), đồng bộ lại mỗi khi nhận heartbeat (15s), reconnect, hoặc sự kiện WebSocket.
- **Auto-Submit Job:** Scheduled job phía Backend chạy mỗi 10 giây quét các attempt `IN_PROGRESS`/`INTERRUPTED` có `now() >= deadline_at + grace_period`, dùng khóa hàng (`SELECT ... FOR UPDATE SKIP LOCKED`) để auto-submit idempotent 1 lần duy nhất.

### 4.2. Autosave & Offline Pending Queue
1. Đáp án lưu khóa theo `(attempt_id, question_id)` và danh sách `selected_option_ids` (UUID thực của `exam_question_options`, **không** dùng thứ tự hiển thị A/B/C/D để đảm bảo reshuffle không làm sai bài).
2. Khi thí sinh chọn đáp án:
   - Debounce `400ms` + checkpoint định kỳ mỗi `30s`.
   - Client gán `idempotencyKey = uuid()` và `clientSequence` tăng dần, hiển thị ngay trạng thái **`Chờ đồng bộ`**.
   - Nếu đang offline hoặc request lỗi mạng: đẩy vào hàng đợi cục bộ có giới hạn (`IndexedDB` / `sessionStorage` theo `attemptId`), hiện thông báo gọn *"Mất kết nối mạng. Đáp án đang được lưu tạm."*
   - Khi Backend trả `200 OK` (ghi `student_answers` + append `answer_history` + tăng `answer_version`): client mới chuyển trạng thái sang **`Đã lưu lúc HH:mm:ss`**.
3. Khi reconnect: Client gọi `POST /api/v1/attempts/{id}/reconnect` → Backend trả `attemptState`, `deadlineAt`, `serverNow`, `serverAnswers` (kèm `answerVersion`) → Client gửi lại các pending operations chưa xác nhận theo `clientSequence`; nếu phát hiện conflict phiên bản (ví dụ 2 tab/thiết bị cùng ghi), Backend từ chối ghi đè âm thầm và tự tạo `ExamIncident` loại `DUPLICATE_DEVICE_SESSION` hoặc `ANSWER_SYNC_CONFLICT`.

---

## 5. Giao thức Xác thực Khuôn mặt & Liveness MVP (Độ trễ mục tiêu ≤ 2 giây)

```mermaid
sequenceDiagram
    participant S as Student Browser
    participant B as Spring Boot API
    participant A as FastAPI AI Service
    participant DB as PostgreSQL

    S->>B: POST /api/v1/face/challenges (attemptId)
    B->>DB: Lưu challenge (nonce, type=BLINK|TURN_LEFT|TURN_RIGHT, expiresAt=+45s)
    B-->>S: Trả challengeId, challengeType, instruction (ngắn 1 dòng)
    S->>S: Chụp 6 keyframes trong 2.5s (JPEG 640px, quality 80%)
    S->>B: POST /api/v1/face/verify (challengeId, frames[])
    B->>B: Kiểm tra nonce hợp lệ, chưa dùng, chưa hết hạn
    B->>A: POST /internal/v1/face/verify-liveness (challengeType, frames[])
    A->>A: Quality check + Landmarks (EAR/Yaw) + InsightFace embedding
    A-->>B: livenessPassed, livenessScore, quality, embedding, latencyMs
    B->>DB: Đọc face_profiles.encrypted_embedding → giải mã AES-256-GCM trong RAM
    B->>B: Tính cosineSimilarity(stored, live) và so ngưỡng cấu hình
    B->>DB: Ghi face_verification_logs, liveness_logs, ai_inference_logs (KHÔNG lưu ảnh/vector)
    B-->>S: decision (VERIFIED / RETRY_REQUIRED / NOT_VERIFIED / MANUAL_REVIEW)
```

### Quy tắc xử lý sự cố AI & Chính sách Liveness
- **Ngân sách độ trễ (≤ 2.0s):** Chụp 6 frame 640px (~120–180KB tổng), mạng nội bộ (<50ms), AI inference trên CPU ONNX (~350–900ms cho best-frame ArcFace + MediaPipe landmarks), giải mã + DB (<50ms).
- **Chống ảnh in / ảnh màn hình:** Yêu cầu hành động ngẫu nhiên mỗi phiên (chớp mắt theo tỷ lệ EAR hoặc quay đầu trái/phải theo góc yaw + chuyển động temporal giữa các frame).
- **Thất bại & Fallback:**
  - Chất lượng ảnh kém (tối/mờ/không rõ mặt) → `RETRY_REQUIRED` kèm hướng dẫn ngắn (*"Khuôn mặt chưa rõ, vui lòng chỉnh lại ánh sáng và thử lại."*).
  - Quá 3 lần thất bại → chuyển `MANUAL_REVIEW` và tạo cảnh báo cho giám thị ca thi.
  - `ai-service` timeout / 5xx → trả `SERVICE_UNAVAILABLE`, chuyển luồng sang `MANUAL_REVIEW` theo policy; **tuyệt đối không đánh dấu gian lận**.

---

## 6. Continuous AI Proctoring & Explainable Risk Score (§5.I, §9)

1. **Tần suất mặc định (cấu hình được theo Exam Policy):**
   - Kiểm tra nhanh phía client hoặc định kỳ gửi 1 frame mỗi `30–60 giây` (hoặc kích hoạt ngay khi có sự kiện `visibilitychange` / `camera_resumed`).
2. **Quy tắc chống báo sai (Anti-False-Positive):**
   - `NO_FACE` / `MULTIPLE_FACES`: chỉ tạo Alert `MEDIUM/HIGH` khi xuất hiện **liên tiếp ≥ 2 lần** (hoặc kéo dài vượt ngưỡng giây cấu hình), tránh báo lỗi khi thí sinh cúi nhìn bàn phím 1 giây.
   - `IDENTITY_MISMATCH`: kiểm tra `quality.passed == true` → tự động chụp thêm 1 mẫu xác nhận sau 3 giây → chỉ khi lặp lại mismatch mới tạo Alert `HIGH` và đề xuất giám thị gửi lệnh `request_reverification`. **Không tự động hủy bài.**
3. **Explainable Risk Score (0–100):**
   - Tính bằng tổng trọng số có chặn trần theo từng loại tín hiệu đã lọc nhiễu (ví dụ: tab switch kéo dài, fullscreen exit lặp lại, no-face kéo dài, multi-face, identity mismatch lặp).
   - Mọi bản ghi risk score đều lưu mảng `breakdown: [{ signal, count, weight, contribution }]` để hiển thị minh bạch cho giám thị xem xét và đánh dấu `False Positive` (khi đánh dấu `False Positive`, hệ thống tự trừ điểm đóng góp đó).

