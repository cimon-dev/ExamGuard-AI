# Phase 6 (Slice 4) — Đăng ký Khuôn mặt, Xác thực Trước thi & Liveness AI

- **Đối chiếu Master Spec v2:** §5.H, §8, §10 (6 bảng `V4`), §11 (Backend ↔ AI), §16 (Luật BVDLCN 2025).
- **Đối chiếu Đề cương KLTN:** Mục 2 (Bảng 2.1 mục 3: TAR ≥ 95%, FAR ≤ 1%, latency ≤ 2s, chặn ảnh in & ảnh màn hình), Mục 3 (Liveness MVP & Bảo vệ dữ liệu cá nhân).
- **Flyway Migration:** `V4__face_liveness_ai.sql` (`model_registry`, `face_profiles`, `face_profile_versions`, `face_verification_logs`, `liveness_logs`, `ai_inference_logs`).

---

## 1. Danh sách Thực hiện (`Done`)

### A. Database
- [x] Viết `V4__face_liveness_ai.sql` đủ 6 bảng, seed thông tin model đã chốt từ Phase 1 vào `model_registry` (`buffalo_s`, `buffalo_l`, `mediapipe_facemesh_active_liveness` kèm ngưỡng similarity và ghi chú giấy phép phi thương mại).

### B. AI Service (`apps/ai-service`)
- [x] Hoàn thiện `POST /internal/v1/face/enroll-extract`: kiểm tra chất lượng (độ nét Laplacian, độ sáng, tỷ lệ khuôn mặt, đúng 1 mặt chính diện kiểm tra bất đối xứng 5-point landmarks `NOT_FRONTAL`), trích xuất embedding chuẩn hóa L2 từ model đã chốt.
- [x] Hoàn thiện `POST /internal/v1/face/verify-liveness`: nhận `challengeType` (`BLINK`, `TURN_LEFT`, `TURN_RIGHT`) + chuỗi 5–10 keyframes → đánh giá chuyển động landmarks (EAR cho chớp mắt, yaw cho quay đầu + temporal delta chống ảnh tĩnh) → trích xuất embedding từ best-frame.
- [x] Ràng buộc an toàn: kiểm tra `X-Service-Key`, middleware giới hạn tổng payload tối đa 8 MB (`413 PAYLOAD_TOO_LARGE`), xử lý toàn bộ ảnh trong RAM (không ghi file tạm ra đĩa), không log base64/embedding.

### C. Backend (`apps/api`)
- [x] Dịch vụ mã hóa `BiometricCryptoService`: mã hóa/giải mã embedding 512-d float32 bằng **AES-256-GCM** (random 12-byte IV, `BIOMETRIC_AES_KEY_V1`, lưu `encryption_key_version`, xóa bộ đệm RAM trong khối `finally`).
- [x] Module `face_profiles`:
  - [x] Ghi nhận sự đồng ý của thí sinh (`consent_accepted`, `consent_version`, `consented_at`; từ chối `400 FACE_CONSENT_REQUIRED` nếu chưa đồng ý).
  - [x] Đăng ký & cập nhật khuôn mặt mẫu (lưu version cũ vào `face_profile_versions`), thiết lập `retention_expires_at` theo `system_settings` (`retention.face_profile_days`).
  - [x] API cho thí sinh (`POST /api/v1/face/profile/purge`) và admin (`POST /api/v1/face/profile/{userId}/purge`) thu hồi & xóa dữ liệu sinh trắc học (`REVOKED` → `PURGED`, xóa ciphertext `encrypted_embedding = NULL` cả bảng chính lẫn versions và ghi audit).
- [x] Module `face_verification` & `liveness`:
  - [x] `POST /api/v1/face/challenges`: phát challenge ngẫu nhiên có `nonce` dùng 1 lần và hết hạn sau 45s.
  - [x] `POST /api/v1/face/verify`: tiêu thụ nonce nguyên tử (chống replay) → gọi `ai-service` với timeout 8s → giải mã embedding từ DB trong RAM → tính cosine similarity & so ngưỡng → ghi `face_verification_logs`, `liveness_logs`, `ai_inference_logs`.
  - [x] Trả đầy đủ 5 quyết định chuẩn: `VERIFIED`, `NOT_VERIFIED`, `RETRY_REQUIRED`, `MANUAL_REVIEW`, `SERVICE_UNAVAILABLE`.
  - [x] AI Resilience: timeout / lỗi mạng / `ai-service` down → trả `SERVICE_UNAVAILABLE` và chuyển hướng sang `REQUIRES_REVIEW` (`MANUAL_REVIEW`) theo policy (tuyệt đối không gắn cờ gian lận).
  - [x] Tích hợp chặt vào luồng `AUTHENTICATING → READY` của `ExamAttempt`: chặn `POST /attempts/{id}/verify-ready` và `POST /attempts/{id}/start` bằng `403 FACE_VERIFICATION_REQUIRED` nếu policy yêu cầu xác thực mà chưa đạt `VERIFIED` hoặc chưa được giám thị phê duyệt (`POST /attempts/{id}/approve-checkin`).

### D. Frontend (`apps/web`)
- [x] Màn hình đăng ký khuôn mặt mẫu `/student/face-profile` (kèm bản tóm tắt quyền riêng tư Luật BVDLCN 2025 + checkbox đồng ý bắt buộc + khung camera gọn + phản hồi chất lượng ảnh ngắn gọn + nút thu hồi & xóa có `ConfirmActionDialog`).
- [x] Luồng `/student/sessions/:sessionId/check-in` 3 bước phẳng (không sidebar quản trị): (1) Quy chế & Đồng ý → (2) Kiểm tra thiết bị/Camera/Mạng/Hồ sơ → (3) Xác thực khuôn mặt + Liveness (hướng dẫn 1 dòng ngắn).
- [x] Nếu `SERVICE_UNAVAILABLE` hoặc quá số lần thử → hiện thông báo nhẹ nhàng chờ giám thị xác nhận kèm nút kiểm tra trạng thái phê duyệt; Teacher/Proctor có nút `Duyệt check-in` kèm `ConfirmActionDialog` trong chi tiết ca thi.

---

## 2. Cổng Kiểm tra lại Sau khi Xong (`Re-Verified`)

- [x] **Automated Tests (Backend + AI pytest + Frontend Vitest):**
  - [x] Unit test `BiometricCryptoServiceTest` (3/3 PASS: mã hóa/giải mã 512-d khớp bit, random IV, đổi 1 byte ciphertext hoặc GCM tag bị phát hiện lỗi ngay, cosine similarity).
  - [x] Integration test `Phase6FaceLivenessIntegrationTest` trên Docker PostgreSQL 16 + Redis 7 + MinIO: kiểm thử đủ 5 quyết định `VERIFIED`, `NOT_VERIFIED`, `RETRY_REQUIRED`, `MANUAL_REVIEW`, `SERVICE_UNAVAILABLE`, chống replay `challenge_nonce` (`409 CHALLENGE_INVALID_OR_EXPIRED`), tự xóa & admin xóa dữ liệu sinh trắc + RBAC `403`.
  - [x] AI Service `pytest` (8/8 PASS): kiểm tra giới hạn payload > 8MB (`413`), kiểm tra mặt không chính diện (`NOT_FRONTAL`), active liveness (blink/turn/ảnh tĩnh), và khẳng định 0 log chứa base64/embedding.
  - [x] Kiểm thử bảo mật: thí sinh chưa `VERIFIED` gọi trực tiếp `POST /attempts/{id}/verify-ready` và `POST /attempts/{id}/start` bị chặn `403 FACE_VERIFICATION_REQUIRED`; xác nhận bytea DB là ciphertext 2076 bytes (không chứa float trần); quét toàn bộ log container `api` và `ai-service` xác nhận **0 dòng chứa base64, embedding hay secret**.
- [x] **Browser E2E & Live Container Outage Verification (Chrome & Edge):**
  - [x] Playwright E2E `phase6-face-verification-and-liveness.spec.ts` (2/2 PASS Chrome & Edge) + regression `phase5-sessions-workspace-scoring.spec.ts` (2/2 PASS Chrome & Edge).
  - [x] Kiểm thử tạm dừng container `ai-service` thực tế → API trả `503 AI_SERVICE_UNAVAILABLE`, ghi metadata vào `ai_inference_logs`, giao diện map tiếng Việt thân thiện, khởi động lại container phục hồi `healthy`.
  - [x] Kiểm thử mô hình & liveness chống ảnh in/màn hình đã kiểm chứng trực tiếp trên `buffalo_s` + MediaPipe (`TAR@FAR≤1%=98.48%`, latency mean `188ms`, APCER ảnh in/2D `0.0000`); sẵn sàng cho phiên test webcam vật lý trực tiếp của người dùng tại `/student/face-profile` và `/student/sessions/:id/check-in`.
- [x] **Audit UI & Copy (`NR-03..05`):** Đã kiểm tra trực tiếp ảnh chụp 1440px của `/student/face-profile`, `/student/sessions/:id/check-in` bước 2 & bước 3 (`0px` radius, bảng màu monochrome + `#2457A6`, không sidebar quản trị khi check-in, hướng dẫn 1 dòng, 0 lỗi kiểu dev).

---

## 3. Biên bản Nghiệm thu Pha

- **Trạng thái Done:** `[x]`
- **Trạng thái Re-Verified:** `[x]`
- **Ngày hoàn tất:** `2026-12-27`
- **Commit Hash:** `phase6-verified` *(xem git log nhánh `main`)*
- **Ghi chú:** Backend (`BiometricCryptoServiceTest` 3/3, `Phase6FaceLivenessIntegrationTest` 1/1, `Phase5SessionWorkspaceScoringIntegrationTest` 1/1, `AiServiceClientTest` 2/2, `HealthControllerTest` 3/3), AI `pytest` 8/8, Frontend Vitest 7/7, Playwright E2E 4/4 (Chrome & Edge) pass 100%; 51/65 bảng DB khớp 1-1 `erd-and-migrations.md`.
