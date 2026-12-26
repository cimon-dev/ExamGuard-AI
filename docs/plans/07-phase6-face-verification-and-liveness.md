# Phase 6 (Slice 4) — Đăng ký Khuôn mặt, Xác thực Trước thi & Liveness AI

- **Đối chiếu Master Spec v2:** §5.H, §8, §10 (6 bảng `V4`), §11 (Backend ↔ AI), §16 (Luật BVDLCN 2025).
- **Đối chiếu Đề cương KLTN:** Mục 2 (Bảng 2.1 mục 3: TAR ≥ 95%, FAR ≤ 1%, latency ≤ 2s, chặn ảnh in & ảnh màn hình), Mục 3 (Liveness MVP & Bảo vệ dữ liệu cá nhân).
- **Flyway Migration:** `V4__face_liveness_ai.sql` (`model_registry`, `face_profiles`, `face_profile_versions`, `face_verification_logs`, `liveness_logs`, `ai_inference_logs`).

---

## 1. Danh sách Thực hiện (`Done`)

### A. Database
- [ ] Viết `V4__face_liveness_ai.sql` đủ 6 bảng, seed thông tin model đã chốt từ Phase 1 vào `model_registry` (kèm ngưỡng similarity và ghi chú giấy phép phi thương mại).

### B. AI Service (`apps/ai-service`)
- [ ] Hoàn thiện `POST /internal/v1/face/enroll-extract`: kiểm tra chất lượng (độ nét Laplacian, độ sáng, tỷ lệ khuôn mặt, đúng 1 mặt chính diện), trích xuất embedding chuẩn hóa L2 từ model đã chốt.
- [ ] Hoàn thiện `POST /internal/v1/face/verify-liveness`: nhận `challengeType` (`BLINK`, `TURN_LEFT`, `TURN_RIGHT`) + chuỗi 5–10 keyframes → đánh giá chuyển động landmarks (EAR cho chớp mắt, yaw cho quay đầu + temporal delta chống ảnh tĩnh) → trích xuất embedding từ best-frame.
- [ ] Ràng buộc an toàn: kiểm tra `X-Service-Key`, giới hạn payload tối đa 8 MB, xử lý toàn bộ ảnh trong RAM (không ghi file tạm ra đĩa), không log base64/embedding.

### C. Backend (`apps/api`)
- [ ] Dịch vụ mã hóa `BiometricCryptoService`: mã hóa/giải mã embedding 512-d float32 bằng **AES-256-GCM** (random 12-byte IV, `BIOMETRIC_AES_KEY_V1`, lưu `encryption_key_version`).
- [ ] Module `face_profiles`:
  - [ ] Ghi nhận sự đồng ý của thí sinh (`consent_accepted`, `consent_version`, `consented_at`).
  - [ ] Đăng ký & cập nhật khuôn mặt mẫu (lưu version cũ vào `face_profile_versions`), thiết lập `retention_expires_at` theo `system_settings`.
  - [ ] API cho thí sinh / admin thu hồi & xóa dữ liệu sinh trắc học (`REVOKED` → `PURGED`, xóa ciphertext `encrypted_embedding` và ghi audit).
- [ ] Module `face_verification` & `liveness`:
  - [ ] `POST /api/v1/face/challenges`: phát challenge ngẫu nhiên có `nonce` dùng 1 lần và hết hạn sau 45s.
  - [ ] `POST /api/v1/face/verify`: kiểm tra nonce → gọi `ai-service` với timeout 8s → giải mã embedding từ DB trong RAM → tính cosine similarity & so ngưỡng → ghi `face_verification_logs`, `liveness_logs`, `ai_inference_logs`.
  - [ ] Trả đầy đủ 5 quyết định chuẩn: `VERIFIED`, `NOT_VERIFIED`, `RETRY_REQUIRED`, `MANUAL_REVIEW`, `SERVICE_UNAVAILABLE`.
  - [ ] AI Resilience: timeout / lỗi mạng / `ai-service` down → trả `SERVICE_UNAVAILABLE` và chuyển hướng sang `MANUAL_REVIEW` theo policy (tuyệt đối không gắn cờ gian lận).
  - [ ] Tích hợp chặt vào luồng `AUTHENTICATING → READY` của `ExamAttempt`: không cho `start_attempt` nếu policy yêu cầu xác thực mà chưa đạt `VERIFIED` (hoặc chưa được giám thị phê duyệt thủ công).

### D. Frontend (`apps/web`)
- [ ] Màn hình đăng ký khuôn mặt mẫu (kèm bản tóm tắt quyền riêng tư rõ ràng + checkbox đồng ý bắt buộc + khung camera gọn + phản hồi chất lượng ảnh ngắn gọn).
- [ ] Luồng `/student/sessions/:id/check-in` 3 bước phẳng: (1) Quy chế & Đồng ý → (2) Kiểm tra trình duyệt/Camera/Mạng → (3) Xác thực khuôn mặt + Liveness (hướng dẫn 1 dòng ngắn: *"Chớp mắt 2 lần"*, *"Quay nhẹ đầu sang trái"*...).
- [ ] Nếu `SERVICE_UNAVAILABLE` hoặc quá số lần thử → hiện thông báo nhẹ nhàng chờ giám thị xác nhận, không hiện mã lỗi kỹ thuật.

---

## 2. Cổng Kiểm tra lại Sau khi Xong (`Re-Verified`)

- [ ] **Automated Tests (Backend + AI pytest):**
  - [ ] Unit test `BiometricCryptoService` (mã hóa/giải mã khớp bit, đổi 1 byte ciphertext bị GCM phát hiện lỗi ngay).
  - [ ] Integration test (WireMock / Docker AI): kiểm thử đủ 5 quyết định `VERIFIED`, `NOT_VERIFIED`, `RETRY_REQUIRED`, `MANUAL_REVIEW`, `SERVICE_UNAVAILABLE`, chống replay `challenge_nonce` dùng lại lần 2.
  - [ ] Kiểm thử bảo mật: thí sinh chưa `VERIFIED` gọi trực tiếp `POST /attempts/{id}/start` bị chặn; kiểm tra DB xác nhận cột `encrypted_embedding` không đọc được dạng float trần; grep toàn bộ log container `api` và `ai-service` xác nhận **0 dòng chứa base64 hay mảng embedding**.
- [ ] **Manual Webcam Verification (Chrome & Edge):**
  - [ ] Test đúng người → `VERIFIED` và vào thi thành công, đo tổng độ trễ (mục tiêu ≤ 2s).
  - [ ] Test người khác ngồi thay → `NOT_VERIFIED`.
  - [ ] Test giơ ảnh in & ảnh trên màn hình điện thoại → bị chặn bởi Active Liveness (`LIVENESS_FAILED`).
  - [ ] Tạm dừng container `ai-service` → kiểm tra giao diện hiện thông báo tiếng Việt thân thiện, chuyển sang chờ giám thị xác nhận.
- [ ] **Audit UI & Copy (`NR-03..05`):** Luồng check-in tối giản, hướng dẫn ngắn 1 dòng, không chữ thừa, `0px` radius.

---

## 3. Biên bản Nghiệm thu Pha

- **Trạng thái Done:** `[ ]`
- **Trạng thái Re-Verified:** `[ ]`
- **Ngày hoàn tất:** _—_
- **Commit Hash:** _—_
- **Ghi chú:** _—_

