# Phase 7 (Slice 5) — Giám sát Trình duyệt, Continuous AI Proctoring & Realtime Alerts

- **Đối chiếu Master Spec v2:** §5.I, §5.J, §9 (Threat Matrix & Explainable Risk Score), §10 (4 bảng `V5`), §11 (WebSocket).
- **Đối chiếu Đề cương KLTN:** Mục 2 (Bảng 2.1 mục 4), Mục 3 (Bảng 3.1 Mô hình mối đe dọa trên Chrome & Edge).
- **Flyway Migration:** `V5__proctoring_evidence.sql` (`evidence_assets`, `proctoring_events`, `proctoring_alerts`, `proctoring_reviews`).

---

## 1. Danh sách Thực hiện (`Done`)

### A. Database
- [x] Viết `V5__proctoring_evidence.sql` đủ 4 bảng, unique partial index `(attempt_id, source, sequence_no)`, index `(attempt_id, server_timestamp DESC)`, `(session_id, severity)`, `(status, retention_expires_at)` (tổng 55/65 bảng khớp 1-1 `erd-and-migrations.md`).

### B. AI Service (`apps/ai-service`)
- [x] Hoàn thiện `POST /internal/v1/proctoring/analyze-frame`: phát hiện `faceCount` (0, 1, ≥2), kiểm tra chất lượng/che camera (`OBSTRUCTED` / `CAMERA_OBSTRUCTED`), trích xuất embedding L2 khi có đúng 1 mặt, ước lượng góc nhìn/head pose (`yaw`, `lookingAway`, flag `HEAD_TURNED_AWAY`) từ 5-point landmarks.

### C. Backend (`apps/api`)
- [x] Cấu hình **Spring WebSocket + STOMP** (`/ws`):
  - [x] `WebSocketAuthChannelInterceptor` xác thực JWT trong STOMP `CONNECT` header `Authorization: Bearer ...` (kiểm tra cả thu hồi token trong Redis, không dùng query string).
  - [x] Kiểm tra quyền & phạm vi ca thi/lượt thi trước khi cho phép `SUBSCRIBE` vào `/topic/sessions/{sessionId}/*` hoặc `/user/queue/attempt/{attemptId}/*`.
- [x] Module `proctoring`:
  - [x] `POST /api/v1/proctoring/attempts/{attemptId}/events/batch`: tiếp nhận sự kiện trình duyệt theo lô có `sequence_no` chống trùng, phân loại severity (`INFO`/`LOW`/`MEDIUM`/`HIGH`/`CRITICAL`) theo policy, ghi `proctoring_events`.
  - [x] `POST /api/v1/proctoring/attempts/{attemptId}/ai-frame`: nhận frame định kỳ từ thí sinh → gọi `ai-service` → so khớp embedding (nếu 1 mặt & có hồ sơ) trong RAM → áp dụng **quy tắc chống báo sai** (1 mẫu `NO_FACE`/`MULTIPLE_FACES` đơn lẻ không tạo alert; ≥ 2 mẫu liên tiếp mới tạo alert; `IDENTITY_MISMATCH` kiểm tra chất lượng + yêu cầu mẫu xác nhận sau 3s trước khi báo alert; **không tự động hủy bài**).
  - [x] **Explainable Risk Score Engine:** Tính điểm rủi ro (0–100) kèm mảng `explanation_json` ghi rõ loại tín hiệu, số lần, trọng số, trần điểm, điểm đóng góp và ghi chú tham vấn; tự trừ đúng phần điểm đóng góp khi giám thị đánh dấu `FALSE_POSITIVE`.
  - [x] **Private Evidence Storage (ADR-01):** Khi policy bật `captureEvidenceOnAlert` cho cảnh báo `HIGH`/`CRITICAL`, lưu JPEG vào MinIO private bucket, ghi `evidence_assets` (kèm `sha256_hash` và `retention_expires_at`), cấp phát xem qua `GET /api/v1/evidence/{id}/access-url` (HMAC-SHA256 signed URL 60s có kiểm quyền + phạm vi ca thi + audit) và `GET /api/v1/evidence/{id}/content` (`Cache-Control: no-store`, hết hạn trả `403 EVIDENCE_LINK_EXPIRED`).
  - [x] API Review cảnh báo (`POST /api/v1/proctoring/alerts/{id}/review`): hỗ trợ `FALSE_POSITIVE`, `NORMAL`, `NEEDS_FOLLOWUP`, `ESCALATE_INCIDENT` kèm ghi chú bắt buộc + audit log.
  - [x] Phát sự kiện realtime qua WebSocket (`/topic/sessions/{sessionId}/alerts` và `/student-status`) tới giám thị/giáo viên của ca thi.

### D. Frontend (`apps/web`)
- [x] **Browser & Continuous AI Proctoring Monitor** (`useExamProctoring`) tích hợp vào `ExamShell` (`AttemptWorkspacePage.tsx`):
  - [x] Theo dõi `visibilitychange`, `blur/focus`, `fullscreenchange`, `copy/cut/paste`, `contextmenu`, `beforeunload`, `camera track ended`, `offline/online`, phím tắt rủi ro và DevTools heuristic (gắn nhãn tín hiệu phụ trợ).
  - [x] Gửi batch mỗi 5s (hoặc ngay lập tức có throttle cho sự kiện quan trọng), chống request storm.
  - [x] Periodic camera capture theo `aiCheckIntervalSeconds` của policy + mẫu xác nhận sau 3s khi cần + tự động gửi kèm khi quay lại tab.
- [x] **Proctor Monitoring View (`/proctor/sessions` và `/proctor/sessions/:sessionId`):**
  - [x] Bố cục phẳng theo `NR-03..05`: Thanh tổng hợp 1 dòng + thanh lọc + bảng danh sách thí sinh trực tiếp + Drawer chi tiết (Cảnh báo & Giải thích Risk Score, xem ảnh evidence qua signed URL 60s, Dòng thời gian sự kiện, Đánh giá `Báo nhầm / Bình thường / Cần theo dõi / Chuyển sự cố`).
  - [x] Cập nhật STOMP WebSocket realtime in-place vào cache KHÔNG làm mất vị trí cuộn hay đóng Drawer giám thị đang mở.

---

## 2. Cổng Kiểm tra lại Sau khi Xong (`Re-Verified`)

- [x] **Backend Integration Tests (`Phase7ProctoringWebSocketEvidenceIntegrationTest` trên Docker PostgreSQL 16 + Redis 7 + MinIO):**
  - [x] Kiểm thử batch browser events + chống trùng `sequence_no` (gửi lặp deduplicate 2/2).
  - [x] Kiểm thử chống báo sai Continuous AI: 1 frame `NO_FACE` đơn lẻ không tạo alert; 2+ frame liên tiếp mới tạo alert `NO_FACE_PERSISTENT` + lưu MinIO evidence + cộng Risk Score có `explanation_json`; `IDENTITY_MISMATCH` lần 1 trả `confirmationRequired=true`, lần 2 mới tạo alert và attempt giữ nguyên `IN_PROGRESS`; đánh dấu `FALSE_POSITIVE` giảm chính xác phần điểm đóng góp.
  - [x] Kiểm thử WebSocket Security (`WebSocketAuthChannelInterceptor`): thiếu JWT bị từ chối; Student và Proctor ngoài ca cố `SUBSCRIBE` vào `/topic/sessions/{id}/alerts` bị từ chối `AccessDeniedException`; Proctor được gán ca được phép `SUBSCRIBE`.
  - [x] Kiểm thử Evidence Signed URL (ADR-01): Proctor được gán ca mở được ảnh JPEG (`Cache-Control: no-store`); link hết hạn trả `403 EVIDENCE_LINK_EXPIRED`; Proctor ngoài ca và Student gọi `/access-url` bị chặn `403`.
- [x] **AI Service `pytest` (9/9 PASS):** Đã kiểm thử `/internal/v1/proctoring/analyze-frame` (`OBSTRUCTED`, `MULTIPLE_FACES`, `OK` + head pose).
- [x] **Cross-Browser Playwright E2E (Chrome & Edge — 6/6 PASS cho Phase 5 + Phase 6 + Phase 7):**
  - [x] Proctor mở `/proctor/sessions/:id` → kết nối STOMP `Trực tiếp` → mở sẵn Drawer chi tiết thí sinh → sự kiện trình duyệt phát sinh đẩy realtime qua WebSocket vào bảng và Drawer mà không đóng Drawer → Proctor đánh dấu `FALSE_POSITIVE` → Risk Score giảm từ `7 / 100` về `0 / 100`.
- [x] **Audit UI & Copy (`NR-03..05`):** Đã kiểm tra ảnh chụp 1440px live (`phase7-proctor-monitor-drawer-1440.png`): `0px` radius, bảng phẳng gọn, không có cụm từ kết luận *"Thí sinh gian lận"* (chỉ dùng *"Tín hiệu bất thường cần xem xét"*), không nhấp nháy gây rối; quét log container xác nhận `ApiStackTrace=False`, `ApiBiometricLeak=False`, `AiBiometricLeak=False`, `ApiSecretLeak=False`.

---

## 3. Biên bản Nghiệm thu Pha

- **Trạng thái Done:** `[x]`
- **Trạng thái Re-Verified:** `[x]`
- **Ngày hoàn tất:** `2026-12-27`
- **Commit Hash:** `phase7-verified` *(xem git log nhánh `main`)*
- **Ghi chú:** Backend `Phase7ProctoringWebSocketEvidenceIntegrationTest` PASS, AI `pytest` 9/9 PASS, Frontend `tsc`/`eslint`/Vitest 7/7 PASS, Playwright E2E 6/6 PASS (Chrome & Edge cho Phase 5, 6, 7); 55/65 bảng DB khớp 1-1 `erd-and-migrations.md`.
