# Phase 1 — Khung Monorepo, Hạ tầng Docker/VPS & AI PoC Benchmark

- **Đối chiếu Master Spec v2:** §1, §8, §12, §19 (bước 1–2), §23.
- **Đối chiếu Đề cương KLTN:** Mục 2 (Bảng 2.1 mục 2–3), Mục 4 (So sánh ≥ 2 mô hình trên LFW + mẫu thật, kiểm tra license InsightFace).
- **Đối chiếu Quy tắc mới:** `NR-02` (Docker test nhanh & VPS-ready).

---

## 1. Danh sách Thực hiện (`Done`)

### A. Khởi tạo Monorepo & Build Harness
- [ ] Tạo `apps/web`: React + TypeScript strict + Vite + pnpm + Tailwind CSS + Vitest + Playwright config + `Dockerfile` (dev & multi-stage Nginx prod).
- [ ] Tạo `apps/api`: Java 21 + Spring Boot 3.4 + Maven Wrapper (`mvnw`) + Spring Web, Security, Data JPA, Flyway, Validation, WebSocket, Actuator, Springdoc OpenAPI, Redis, MinIO SDK, Testcontainers + `Dockerfile` (multi-stage Temurin 21).
- [ ] Tạo `apps/ai-service`: Python 3.11 + FastAPI + Uvicorn + OpenCV + InsightFace (ONNX Runtime) + MediaPipe + pytest + `Dockerfile` (CPU-default chuẩn VPS) & tùy chọn `Dockerfile.gpu`.
- [ ] Tạo `infra/nginx/dev.conf`, `infra/nginx/prod.conf` (1 cổng duy nhất cho `/`, `/api/v1`, `/ws`, sẵn sàng SSL/TLS).
- [ ] Tạo `docker-compose.yml` (dev/test: Postgres 16, Redis 7, MinIO, Mailpit, AI, API, Web, Nginx), `docker-compose.test.yml` (chạy test tự động nhanh), `docker-compose.prod.yml` (cấu hình VPS có resource limits, restart policy, healthchecks), `.env.example`.
- [ ] Thiết lập endpoint `/health`, `/ready` ở `api` và `ai-service`; xác thực nội bộ `X-Service-Key` + `X-Correlation-Id`.

### B. AI PoC & Benchmark So sánh Mô hình (`experiments/ai-benchmark/`)
- [ ] Thiết lập giao thức thực nghiệm có kiểm soát (protocol, điều kiện ánh sáng, góc nghiêng, kính, khẩu trang, nguồn dữ liệu LFW + mẫu tự thu thập có consent).
- [ ] Xây script benchmark so sánh **ArcFace (InsightFace)** vs **FaceNet (DeepFace)** trên cùng tập dữ liệu.
- [ ] Tính và xuất biểu đồ/bảng chỉ số: **FAR, FRR, TAR@FAR=1%, EER, latency trên CPU (mô phỏng VPS) vs GPU (GTX 1650)**.
- [ ] Xây PoC **Active Liveness** (chớp mắt EAR + quay đầu yaw/pitch qua landmarks) và kiểm thử tấn công giả mạo bằng ảnh in & ảnh trên màn hình điện thoại (tham chiếu ISO/IEC 30107).
- [ ] Ghi nhận kết quả thực nghiệm, chốt mô hình chính thức, ngưỡng similarity và lưu ý giấy phép phi thương mại InsightFace vào `docs/07-ai-research/poc-benchmark-report.md`.

---

## 2. Cổng Kiểm tra lại Sau khi Xong (`Re-Verified`)

- [ ] Chạy `docker compose up --build -d`: toàn bộ container đạt trạng thái `healthy` không lỗi khởi động.
- [ ] Truy cập qua Nginx `http://localhost` (Web), `http://localhost/api/v1/health` (API), Swagger UI (dev) đều hoạt động.
- [ ] Kiểm tra cách ly mạng: `ai-service`, `postgres`, `redis`, `minio` không kết nối trực tiếp được từ ngoài mạng `edge_net` ở cấu hình prod; `api` gọi `ai-service` thành công khi đúng `X-Service-Key` và bị `401` khi thiếu/sai key.
- [ ] Chạy `docker compose -f docker-compose.test.yml run --rm api-test ./mvnw test` và `pytest` cho `ai-service` pass 100%.
- [ ] Chạy `pnpm --dir apps/web typecheck` và `pnpm --dir apps/web build` pass 100%.
- [ ] Xác nhận báo cáo `docs/07-ai-research/poc-benchmark-report.md` có đủ bảng FAR/FRR/TAR@FAR/EER, latency CPU (đối chiếu mục tiêu ≤ 2s), kết quả chống ảnh in/màn hình và mục kiểm tra license.

---

## 3. Biên bản Nghiệm thu Pha

- **Trạng thái Done:** `[ ]`
- **Trạng thái Re-Verified:** `[ ]`
- **Ngày hoàn tất:** _—_
- **Commit Hash:** _—_
- **Ghi chú:** _—_

