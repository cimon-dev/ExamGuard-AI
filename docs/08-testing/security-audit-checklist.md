# Báo cáo Kiểm toán Bảo mật & Quyền riêng tư (Security Audit Checklist — §16)

- **Ngày rà soát:** `2026-12-27`
- **Phạm vi:** Toàn bộ 15 phân hệ (`apps/api`, `apps/ai-service`, `apps/web`, `infra/nginx`, `docker-compose.prod.yml`).

| Hạng mục Kiểm tra | Trạng thái | Bằng chứng triển khai & kiểm thử |
|---|---|---|
| **1. RBAC & Data Scope mọi Endpoint (Least Privilege)** | **PASS** | `@PreAuthorize` trên toàn bộ Controller + `enforceSessionMonitorScope` / `enforceOwner` ở Service; kiểm thử 403 chéo vai trò trong các test tích hợp Phase 3–9. |
| **2. Chống lộ đáp án & giải thích ở API thí sinh** | **PASS** | `AttemptWorkspaceResponse` không chứa `isCorrect`/`explanation`; `ScoringService` chỉ trả chi tiết đáp án khi `is_published = true` hoặc chính sách cho phép. |
| **3. Bảo vệ JWT & Refresh Token Reuse Detection** | **PASS** | Access Token ngắn hạn + Refresh Token hash lưu DB, xoay vòng mỗi lần refresh; dùng lại token cũ tự động thu hồi toàn bộ `token_family_id` (kiểm thử Phase 3 IT). |
| **4. Khóa 4 lớp cho mọi hành động nhạy cảm** | **PASS** | Permission + Scope + `ConfirmActionDialog` nêu hậu quả + `reason` bắt buộc (thiếu → `400 VALIDATION_FAILED`) + `audit_logs` lưu `before_json`/`after_json` & `trace_id`. |
| **5. Mã hóa sinh trắc học AES-256-GCM & Không log dữ liệu nhạy cảm** | **PASS** | `BiometricCryptoService` dùng IV 12-byte ngẫu nhiên + GCM tag 128-bit (`BiometricCryptoServiceTest` 3/3 + `Phase6FaceLivenessIntegrationTest` xác minh ciphertext không chứa float vector gốc); audit log container xác nhận 0 rò rỉ `data:image/`, `Bearer`, `encrypted_embedding`. |
| **6. Bằng chứng Private MinIO & Signed URL 60s (ADR-01)** | **PASS** | MinIO không public; truy cập qua `/api/v1/evidence/{id}/access-url` có kiểm quyền + HMAC-SHA256 TTL 60s + ghi `audit_logs`. |
| **7. Privacy Retention & Deletion (Luật BVDLCN 2025)** | **PASS** | `PrivacyRetentionJobService` chạy định kỳ 02:00 + kích hoạt tay từ `/admin/settings`; kiểm thử Phase 9 IT xác minh ảnh quá hạn bị xóa vật lý trên MinIO (`objectExists == false`) và `face_profiles.encrypted_embedding == null`, trạng thái `PURGED`. |
| **8. WebSocket STOMP Security** | **PASS** | `WebSocketAuthChannelInterceptor` xác thực JWT ở frame `CONNECT` và kiểm quyền từng topic `/topic/sessions/*`, `/topic/attempts/*`, `/topic/users/*` (Phase 7 & 8 IT). |
| **9. Chống SQLi / XSS / File Upload độc hại / Rate Limit** | **PASS** | JPA/Hibernate parameterized queries; React auto-escape; kiểm tra magic bytes PNG/JPEG/WebP + giới hạn dung lượng (5MB upload / 8MB AI payload → 413); Nginx `limit_req` + `X-Content-Type-Options`, `X-Frame-Options: DENY`, `HSTS`. |
| **10. Cô lập mạng Production & Khóa Swagger/Actuator** | **PASS** | `docker-compose.prod.yml` đặt `internal_net: internal: true`, non-root `appuser`, `read_only: true` cho `api`, không hardcode secret mặc định; `infra/nginx/prod.conf` + `application-prod.yml` chặn `/swagger-ui`, `/v3/api-docs`, `/actuator`. |

