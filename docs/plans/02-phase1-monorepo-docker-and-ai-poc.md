# Phase 1 — Khung Monorepo, Hạ tầng Docker/VPS & AI PoC Benchmark

- **Đối chiếu Master Spec v2:** §1, §8, §12, §19 (bước 1–2), §23.
- **Đối chiếu Đề cương KLTN:** Mục 2 (Bảng 2.1 mục 2–3), Mục 4 (So sánh ≥ 2 mô hình trên LFW + mẫu thật, kiểm tra license InsightFace).
- **Đối chiếu Quy tắc mới:** `NR-02` (Docker test nhanh & VPS-ready).

---

## 1. Danh sách Thực hiện (`Done`)

### A. Khởi tạo Monorepo & Build Harness
- [x] Tạo `apps/web`: React + TypeScript strict + Vite + pnpm + Tailwind CSS + Vitest + Playwright config + `Dockerfile` (dev & multi-stage Nginx prod).
- [x] Tạo `apps/api`: Java 21 + Spring Boot 3.4 + Maven Wrapper (`mvnw`) + Spring Web, Security, Data JPA, Flyway, Validation, WebSocket, Actuator, Springdoc OpenAPI, Redis, MinIO SDK, Testcontainers + `Dockerfile` (multi-stage Temurin 21).
- [x] Tạo `apps/ai-service`: Python 3.11 + FastAPI + Uvicorn + OpenCV + InsightFace (ONNX Runtime) + MediaPipe + pytest + `Dockerfile` (CPU-default chuẩn VPS) & tùy chọn `Dockerfile.gpu`.
- [x] Tạo `infra/nginx/dev.conf`, `infra/nginx/prod.conf` (1 cổng duy nhất cho `/`, `/api/v1`, `/ws`, sẵn sàng SSL/TLS).
- [x] Tạo `docker-compose.yml` (dev/test: Postgres 16, Redis 7, MinIO, Mailpit, AI, API, Web, Nginx), `docker-compose.test.yml` (chạy test tự động nhanh), `docker-compose.prod.yml` (cấu hình VPS có resource limits, restart policy, healthchecks), `.env.example`.
- [x] Thiết lập endpoint `/health`, `/ready` ở `api` và `ai-service`; xác thực nội bộ `X-Service-Key` + `X-Correlation-Id`.

### B. AI PoC & Benchmark So sánh Mô hình (`experiments/ai-benchmark/`)
- [x] Thiết lập giao thức thực nghiệm có kiểm soát (protocol, tập chuẩn LFW 400 cặp cân bằng, chuẩn bị protocol cho mẫu webcam thật Phase 6/9).
- [x] Xây script benchmark so sánh **ArcFace (InsightFace `buffalo_s` & `buffalo_l`)** vs **FaceNet (`InceptionResnetV1` VGGFace2)** trên cùng tập dữ liệu.
- [x] Tính và xuất biểu đồ/bảng chỉ số: **FAR, FRR, TAR@FAR=1%, TAR@FAR=0.1%, EER, ROC AUC, latency trên CPU (mô phỏng VPS)**.
- [x] Xây PoC **Active Liveness** (chớp mắt EAR + quay đầu yaw qua MediaPipe FaceMesh + temporal motion) và kiểm thử tấn công giả mạo bằng ảnh in & ảnh trên màn hình 2D (tham chiếu ISO/IEC 30107).
- [x] Ghi nhận kết quả thực nghiệm, chốt mô hình chính thức (`buffalo_s` mặc định, `buffalo_l` tùy chọn), ngưỡng similarity (`0.35`) và lưu ý giấy phép phi thương mại InsightFace vào `docs/07-ai-research/poc-benchmark-report.md`.

---

## 2. Cổng Kiểm tra lại Sau khi Xong (`Re-Verified`)

- [x] Chạy `docker compose up --build -d --wait`: toàn bộ 8 container đạt trạng thái `healthy` / `Up` không lỗi khởi động.
- [x] Truy cập qua Nginx `http://localhost` (`200`), `http://localhost/api/v1/health` (`200` + `X-Trace-Id`), `http://localhost/api/v1/health/ai` (`200`, `ready: true`, `modelName: buffalo_s`), Swagger OpenAPI `/v3/api-docs` (`200`).
- [x] Kiểm tra cách ly mạng & bảo mật: `ai-service`, `postgres`, `redis`, `minio` nằm trong `internal_net`; `api` gọi `ai-service` thành công khi đúng `X-Service-Key` và bị `401` khi thiếu/sai key; `docker-compose.prod.yml config` hợp lệ (`exit 0`).
- [x] Chạy `docker compose -f docker-compose.test.yml run --rm api-test` (5/5 pass) và `ai-test` (6/6 pass) đạt 100%.
- [x] Chạy `pnpm --dir apps/web typecheck`, `lint`, `test` (1/1) và `build` đạt 100%.
- [x] Xác nhận báo cáo `docs/07-ai-research/poc-benchmark-report.md` có đủ bảng FAR/FRR/TAR@FAR/EER, biểu đồ ROC & FAR/FRR, latency CPU (`188.2 ms` — đạt xa mục tiêu ≤ 2s), kết quả chặn 100% ảnh in/màn hình 2D và mục kiểm tra license.

---

## 3. Biên bản Nghiệm thu Pha

- **Trạng thái Done:** `[x]`
- **Trạng thái Re-Verified:** `[x]`
- **Ngày hoàn tất:** `2026-12-27`
- **Commit Hash:** `phase1-monorepo-ai-poc`
- **Ghi chú:** Dùng `cgr.dev/chainguard/minio:latest` thay thế image MinIO Docker Hub cũ không còn public; tối ưu `allowed_modules=["detection","recognition"]` cho `InsightFaceAdapter` giúp `ai-service` sẵn sàng trong 22s và tiết kiệm RAM trên VPS.

