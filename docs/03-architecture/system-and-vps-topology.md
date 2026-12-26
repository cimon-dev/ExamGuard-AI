# Kiến trúc Hệ thống, Hợp đồng Giao tiếp & Topology Docker/VPS

Đối chiếu: `ExamGuard_AI_Master_Specification_v2.md` (§1, §8, §11, §16, §17) và `NR-02`.

---

## 1. Topology đồng nhất giữa Docker Dev/Test và VPS Production

Hệ thống sử dụng mô hình **Modular Monolith (`apps/api`) + 1 AI Service (`apps/ai-service`) + 1 Web App (`apps/web`)**, đóng gói hoàn toàn qua Docker Compose và đi qua **1 cổng Nginx Reverse Proxy duy nhất**.

```mermaid
flowchart LR
    User["Chrome / Edge Client"] -->|HTTP/HTTPS :80/:443| Nginx["Nginx Reverse Proxy"]
    subgraph edge_net ["edge_net (Public Entry)"]
        Nginx
    end
    subgraph internal_net ["internal_net (Isolated — No Public Ports)"]
        Nginx -->|"/"| Web["apps/web (Static Nginx / Vite Dev)"]
        Nginx -->|"/api/v1/* & /ws/*"| Api["apps/api (Spring Boot 3.4 / Java 21)"]
        Api -->|JDBC Pool| Pg["PostgreSQL 16 + Flyway"]
        Api -->|Lettuce| Redis["Redis 7 (RateLimit / Revocation / Cache)"]
        Api -->|Internal HTTP + X-Service-Key| Ai["apps/ai-service (FastAPI / Python 3.11)"]
        Api -->|S3 API Private| Minio["MinIO (Private Evidence Bucket)"]
        Api -->|SMTP Optional| Smtp["Mailpit (Dev) / SMTP (VPS)"]
    end
```

### Bảng phân tách mạng & giới hạn tài nguyên đề xuất (VPS 4 vCPU / 8 GB RAM)

| Service | Image chuẩn | Network | Port public (Prod) | RAM limit (Prod) | Healthcheck |
|---|---|---|---|---|---|
| `nginx` | `nginx:1.27-alpine` | `edge_net`, `internal_net` | `80`, `443` | 128 MB | `GET /nginx-health` |
| `web` | `node:22-alpine` → `nginx:1.27-alpine` | `internal_net` | Không | 128 MB | `GET /` |
| `api` | `eclipse-temurin:21-jre-alpine` | `internal_net` | Không | 1536 MB | `GET /actuator/health/readiness` |
| `ai-service` | `python:3.11-slim` | `internal_net` | Không | 2048 MB | `GET /ready` |
| `postgres` | `postgres:16-alpine` | `internal_net` | Không | 1536 MB | `pg_isready` |
| `redis` | `redis:7-alpine` | `internal_net` | Không | 256 MB | `redis-cli ping` |
| `minio` | `minio/minio:latest` | `internal_net` | Không | 512 MB | `curl /minio/health/live` |
| `mailpit` *(dev only)* | `axllent/mailpit` | `internal_net` | `8025` (chỉ local) | 64 MB | HTTP check |

---

## 2. Các Quyết định Kiến trúc Cốt lõi (ADRs)

### ADR-01: Lưu trữ & Cấp phát Evidence qua MinIO Nội bộ + Signed URL ngắn hạn từ Backend
- **Vấn đề:** Nếu tạo AWS SigV4 presigned URL trực tiếp từ MinIO bằng hostname nội bộ (`minio:9000`), trình duyệt ngoài không truy cập được; đổi `Host` qua Nginx lại rất dễ gãy chữ ký giữa `http://localhost` và `https://domain.vn` trên VPS.
- **Quyết định:**
  1. MinIO nằm hoàn toàn trong `internal_net`, bucket ở chế độ **private**.
  2. Khi Proctor/Teacher có quyền yêu cầu xem evidence (`GET /api/v1/evidence/{id}/access-url`), Backend kiểm tra RBAC + Data Scope, ghi audit, sinh **HMAC-SHA256 signed URL ngắn hạn 60 giây**: `/api/v1/evidence/{id}/content?exp=<unix>&sig=<hmac>&uid=<actorId>`.
  3. Endpoint `/content` xác thực chữ ký + hết hạn rồi stream trực tiếp từ MinIO về client với `Cache-Control: private, no-store`.
- **Lợi ích:** Chạy ổn định 100% ở cả `localhost` Docker lẫn VPS HTTPS, không bao giờ lộ bucket MinIO ra Internet, mọi lượt xem evidence đều truy vết được.

### ADR-02: Mã hóa Face Embedding bằng AES-256-GCM trong PostgreSQL
- Embedding từ model (ví dụ 512 float32 = 2048 bytes) được `apps/api` mã hóa bằng **AES-256-GCM** (random 12-byte IV + 16-byte auth tag) trước khi lưu vào `face_profiles.encrypted_embedding` (`BYTEA`), kèm cột `encryption_key_version` để hỗ trợ xoay khóa (key rotation).
- `ai-service` không giữ DB; khi xác thực, `apps/api` giải mã embedding trong RAM, gửi vector + ảnh frame qua kênh nội bộ `internal_net` (hoặc `ai-service` trả embedding của frame để `apps/api` tính cosine similarity trực tiếp trên Java — **tối ưu hơn nữa về quyền riêng tư vì embedding gốc của thí sinh không bao giờ rời khỏi `apps/api`!**).
- **Chốt thiết kế tối ưu:** `ai-service` chỉ nhận frame ảnh, thực hiện `quality → detection → alignment → liveness → extract embedding` và trả về vector tạm; **Backend (`apps/api`) tự tính cosine similarity và so ngưỡng với embedding đã giải mã từ DB**, sau đó hủy ngay trong bộ nhớ. Điều này giảm payload mạng và tăng bảo mật tuyệt đối.

### ADR-03: Phân quyền 4 vai trò hợp nhất Đề cương & Master Spec v2
- Hệ thống có 4 vai trò chuẩn: `ADMIN`, `TEACHER`, `PROCTOR`, `STUDENT`.
- Authorization kiểm tra theo **Permission Code + Resource Scope** (không hardcode role name rải rác).
- `TEACHER` được cấp sẵn quyền `PROCTORING_READ`, `PROCTORING_REVIEW`, `INCIDENT_ASSIGN`, `INCIDENT_RESOLVE` trong phạm vi các ca thi được phân công (đáp ứng đồng thời mô hình 3 vai trò của Đề cương và 4 vai trò của Master Spec v2).
- `ADMIN` mặc định **không** có quyền `BIOMETRIC_RAW_READ`.

### ADR-04: Email/SMTP tách rời (Mailpit cho Dev, SMTP thật cho VPS)
- Thông báo In-app là kênh chính, luôn hoạt động ngay cả khi tắt email (`SMTP_ENABLED=false`).
- Môi trường Docker dev/test dùng **Mailpit** để kiểm thử tự động luồng quên mật khẩu và thông báo email mà không phụ thuộc dịch vụ bên ngoài.

---

## 3. Quy ước REST API (`/api/v1`) & WebSocket (STOMP)

### 3.1. Response & Error Contract thống nhất
- Tất cả timestamp dùng chuẩn **UTC ISO-8601** (`2026-12-27T01:30:00Z`).
- Pagination thống nhất: `?page=0&size=20&sort=createdAt,desc` → trả `{ items, page, size, totalItems, totalPages }`.
- Idempotency cho các request quan trọng (`autosave`, `submit`, `extend-time`, `reset`): header bắt buộc `Idempotency-Key: <uuid>`.
- Correlation Tracing: mọi request gắn `X-Trace-Id` (nếu client không gửi, Backend tự sinh UUID) và trả về trong response header lẫn error body.

**Format lỗi chuẩn (KHÔNG bao giờ chứa stack trace hay thông báo dev cho UI):**
```json
{
  "code": "ATTEMPT_TIME_EXPIRED",
  "traceId": "9f2a7c1e-3a45-4c88-b6a1-1f8e2b54d112",
  "timestamp": "2026-12-27T01:35:00Z",
  "fieldErrors": [
    { "field": "minutes", "code": "VALUE_OUT_OF_RANGE" }
  ]
}
```

### 3.2. STOMP over WebSocket (`/ws`)
- Handshake qua Nginx (`Upgrade: websocket`, `Connection: Upgrade`), xác thực bằng JWT ở STOMP `CONNECT` frame header `Authorization: Bearer <accessToken>` (không truyền JWT trên query string URL để tránh lộ vào access log Nginx).
- **Channel Authorization Interceptor** kiểm tra quyền & scope trước khi cho phép `SUBSCRIBE`:
  - `/topic/sessions/{sessionId}/overview` — chỉ `TEACHER`/`PROCTOR` được gán ca đó hoặc `ADMIN` có quyền.
  - `/topic/sessions/{sessionId}/student-status` — cập nhật trạng thái thí sinh realtime.
  - `/topic/sessions/{sessionId}/alerts` — cảnh báo giám sát mới.
  - `/topic/sessions/{sessionId}/incidents` — cập nhật sự cố trong ca.
  - `/user/queue/attempt/{attemptId}/control` — lệnh điều khiển gửi riêng tới 1 thí sinh (gia hạn giờ, pause/resume, force submit, yêu cầu xác thực lại, reset).
  - `/user/queue/notifications` — thông báo cá nhân.
- **Nguyên tắc:** WebSocket chỉ là kênh thông báo/đồng bộ nhanh; **PostgreSQL + REST API luôn là nguồn chân lý duy nhất**. Khi client reconnect WS, bắt buộc gọi lại REST để đồng bộ trạng thái đầy đủ.

---

## 4. Hợp đồng Nội bộ Backend ↔ AI Service

- **Base URL nội bộ:** `http://ai-service:8000/internal/v1`
- **Headers bắt buộc:** `X-Service-Key: <AI_INTERNAL_SECRET>`, `X-Correlation-Id: <traceId>`
- **Giới hạn an toàn:** Payload tối đa `8 MB` (chuỗi frame liveness nén JPEG chất lượng 80–85%, cạnh dài ≤ 640px); Connect timeout `2s`, Read timeout `8s` (liveness) / `4s` (single frame).
- **Endpoints nội bộ:**
  - `GET /health` (liveness container) & `GET /ready` (đã load xong model AI vào RAM).
  - `POST /internal/v1/face/enroll-extract` — kiểm tra chất lượng + 1 khuôn mặt duy nhất + trả embedding 512-d + quality metrics.
  - `POST /internal/v1/face/verify-liveness` — nhận `challengeType` (`BLINK` | `TURN_LEFT` | `TURN_RIGHT`) + chuỗi 5–10 keyframes → kiểm tra liveness + quality + trích xuất embedding best-frame.
  - `POST /internal/v1/proctoring/analyze-frame` — nhận 1 frame định kỳ → trả `faceCount`, `quality`, `embedding` (nếu có đúng 1 mặt), `headPose` (nếu bật), `flags` (`NO_FACE`, `MULTIPLE_FACES`, `LOW_QUALITY`, `OBSTRUCTED`).
- **Response chuẩn từ AI Service:**
```json
{
  "requestId": "9f2a7c1e-...",
  "task": "VERIFY_LIVENESS",
  "status": "OK",
  "livenessPassed": true,
  "livenessScore": 0.91,
  "faceCount": 1,
  "quality": { "blur": 142.5, "brightness": 118.0, "faceSizeRatio": 0.24, "passed": true },
  "embedding": [0.012, -0.044],
  "modelName": "buffalo_l_arcface",
  "modelVersion": "1.0.0",
  "latencyMs": 380,
  "timestamp": "2026-12-27T01:36:10Z"
}
```
- **Quy tắc log:** `ai-service` và `api` chỉ log `requestId`, `task`, `status`, `faceCount`, `latencyMs`, `modelVersion` — **TUYỆT ĐỐI KHÔNG log ảnh, base64, hay mảng `embedding`**.

---

## 5. Cấu hình Biến Môi trường (`.env.example` chuẩn cho Docker & VPS)

Các biến bắt buộc tách biệt khỏi mã nguồn:
- `APP_ENV` (`dev` | `test` | `prod`), `PUBLIC_BASE_URL`
- `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`
- `REDIS_PASSWORD`
- `MINIO_ROOT_USER`, `MINIO_ROOT_PASSWORD`, `MINIO_BUCKET_EVIDENCE`, `MINIO_BUCKET_ATTACHMENTS`
- `JWT_SECRET`, `JWT_ACCESS_TTL_SECONDS=900`, `JWT_REFRESH_TTL_SECONDS=604800`
- `BIOMETRIC_AES_KEY_V1` (32-byte Base64), `BIOMETRIC_ACTIVE_KEY_VERSION=1`
- `EVIDENCE_SIGNING_SECRET`, `EVIDENCE_URL_TTL_SECONDS=60`
- `AI_INTERNAL_SECRET`, `AI_FACE_MODEL_NAME`, `AI_SIMILARITY_THRESHOLD`
- `SMTP_ENABLED`, `SMTP_HOST`, `SMTP_PORT`, `SMTP_USER`, `SMTP_PASS`, `SMTP_FROM`

