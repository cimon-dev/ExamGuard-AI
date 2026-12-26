# Phase 7 (Slice 5) — Giám sát Trình duyệt, Continuous AI Proctoring & Realtime Alerts

- **Đối chiếu Master Spec v2:** §5.I, §5.J, §9 (Threat Matrix & Explainable Risk Score), §10 (4 bảng `V5`), §11 (WebSocket).
- **Đối chiếu Đề cương KLTN:** Mục 2 (Bảng 2.1 mục 4), Mục 3 (Bảng 3.1 Mô hình mối đe dọa trên Chrome & Edge).
- **Flyway Migration:** `V5__proctoring_evidence.sql` (`evidence_assets`, `proctoring_events`, `proctoring_alerts`, `proctoring_reviews`).

---

## 1. Danh sách Thực hiện (`Done`)

### A. Database
- [ ] Viết `V5__proctoring_evidence.sql` đủ 4 bảng, index `(attempt_id, server_timestamp DESC)`, `(session_id, severity)`, `(status, retention_expires_at)`.

### B. AI Service (`apps/ai-service`)
- [ ] Hoàn thiện `POST /internal/v1/proctoring/analyze-frame`: phát hiện `faceCount` (0, 1, ≥2), kiểm tra chất lượng/che camera (`OBSTRUCTED`), trích xuất embedding khi có đúng 1 mặt, ước lượng góc nhìn/head pose cơ bản (tùy chọn cấu hình).

### C. Backend (`apps/api`)
- [ ] Cấu hình **Spring WebSocket + STOMP** (`/ws`):
  - [ ] Xác thực JWT trong STOMP `CONNECT` header (không dùng query string).
  - [ ] `ChannelInterceptor` kiểm tra quyền & phạm vi ca thi trước khi cho phép `SUBSCRIBE` vào `/topic/sessions/{sessionId}/*` hoặc `/user/queue/attempt/{attemptId}/*`.
- [ ] Module `proctoring`:
  - [ ] `POST /api/v1/proctoring/events/batch`: tiếp nhận sự kiện trình duyệt theo lô có `sequence_no` và idempotency, phân loại severity (`INFO`/`LOW`/`MEDIUM`/`HIGH`/`CRITICAL`) theo policy, ghi `proctoring_events`.
  - [ ] `POST /api/v1/proctoring/ai-frame`: nhận frame định kỳ từ thí sinh → gọi `ai-service` → so khớp embedding (nếu 1 mặt) → áp dụng **quy tắc chống báo sai** (chỉ tạo alert khi `NO_FACE`/`MULTIPLE_FACES` lặp liên tiếp ≥ 2 mẫu; khi `IDENTITY_MISMATCH` kiểm tra chất lượng và yêu cầu xác nhận thêm mẫu trước khi báo alert; **không tự động hủy bài**).
  - [ ] **Explainable Risk Score Engine:** Tính điểm rủi ro (0–100) kèm mảng `explanation_json` ghi rõ từng loại tín hiệu, số lần, trọng số, điểm đóng góp; tự tính lại khi giám thị đánh dấu `FALSE_POSITIVE`.
  - [ ] **Private Evidence Storage (ADR-01):** Khi policy bật lưu ảnh cho cảnh báo mức `HIGH`/`CRITICAL`, lưu JPEG vào MinIO private bucket, ghi `evidence_assets` (kèm `sha256_hash` và `retention_expires_at`), cấp phát xem qua endpoint signed URL 60 giây có kiểm quyền + audit.
  - [ ] API Review cảnh báo (`POST /api/v1/proctoring/alerts/{id}/review`): giám thị đánh dấu `FALSE_POSITIVE`, `NORMAL`, `NEEDS_FOLLOWUP`, hoặc `ESCALATE_INCIDENT` kèm ghi chú.
  - [ ] Phát sự kiện realtime qua WebSocket tới giám thị/giáo viên của ca thi.

### D. Frontend (`apps/web`)
- [ ] **Browser Proctoring Monitor** tích hợp vào `ExamShell`:
  - [ ] Theo dõi `visibilitychange`, `blur/focus`, `fullscreenchange`, `copy/cut/paste`, `contextmenu`, `beforeunload`, `camera track ended`, `offline/online`, phím tắt rủi ro và DevTools heuristic (gắn nhãn tín hiệu phụ).
  - [ ] Gửi batch mỗi 5s hoặc ngay lập tức với sự kiện quan trọng; không tạo request storm.
  - [ ] Periodic camera capture (theo `ai_check_interval_seconds` của policy, mặc định 30–60s) và tự động gửi kèm khi có sự kiện bất thường.
- [ ] **Proctor Monitoring View (`/proctor/sessions/:id`):**
  - [ ] Bố cục phẳng: Bảng danh sách thí sinh trực tiếp + Panel chi tiết dòng thời gian sự kiện, cảnh báo kèm giải thích Risk Score, xem ảnh evidence qua signed URL ngắn hạn, và thao tác Review (`Báo nhầm / Ghi nhận / Tạo sự cố`).
  - [ ] Đảm bảo cập nhật WebSocket realtime KHÔNG làm mất vị trí cuộn hoặc đóng drawer giám thị đang xem.

---

## 2. Cổng Kiểm tra lại Sau khi Xong (`Re-Verified`)

- [ ] **Backend Integration Tests (Testcontainers + MinIO):**
  - [ ] Kiểm thử batch browser events + chống trùng `sequence_no`.
  - [ ] Kiểm thử chống báo sai Continuous AI: 1 frame `NO_FACE` đơn lẻ không tự tạo alert `HIGH`; 2+ frame liên tiếp mới tạo alert và cộng Risk Score có `explanation_json`; đánh dấu `FALSE_POSITIVE` làm giảm đúng phần điểm đóng góp.
  - [ ] Kiểm thử WebSocket Security: Student cố `SUBSCRIBE` vào `/topic/sessions/{id}/alerts` bị từ chối.
  - [ ] Kiểm thử Evidence Signed URL: link hết hạn sau 60s trả `403 EVIDENCE_LINK_EXPIRED`; tài khoản không thuộc ca thi không lấy được access URL.
- [ ] **Manual Cross-Browser Verification (Chrome & Edge):**
  - [ ] Thử đủ các kịch bản Bảng 3.1: chuyển tab, mất focus cửa sổ, thoát fullscreen, copy/paste, chuột phải, rút/tắt camera, che camera, 2 người cùng vào khung hình → xác nhận log & cảnh báo xuất hiện realtime trên màn hình giám thị.
- [ ] **Audit UI & Copy (`NR-03..05`):** Không dùng cụm từ kết luận *"Thí sinh gian lận"*; chỉ dùng *"Tín hiệu bất thường cần xem xét"*; bảng giám sát gọn, ít màu, không nhấp nháy gây rối.

---

## 3. Biên bản Nghiệm thu Pha

- **Trạng thái Done:** `[ ]`
- **Trạng thái Re-Verified:** `[ ]`
- **Ngày hoàn tất:** _—_
- **Commit Hash:** _—_
- **Ghi chú:** _—_

