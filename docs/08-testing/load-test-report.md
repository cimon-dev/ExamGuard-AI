# Báo cáo Kiểm tải Hệ thống — 50 Thí sinh Đồng thời (k6 Load Test Report)

- **Ngày thực nghiệm:** `2026-12-27`
- **Công cụ & Kịch bản:** `grafana/k6:latest` chạy trong mạng Docker nội bộ (`examguard-ai_internal_net`) qua reverse proxy `http://nginx`, mã nguồn kịch bản [infra/scripts/load-test/exam-load-test.js](../../infra/scripts/load-test/exam-load-test.js).
- **Đối chiếu Đề cương KLTN:** Bảng 2.1 Mục 6 (Kiểm tải N thí sinh đồng thời, đo độ trễ, tỷ lệ lỗi và tài nguyên).

---

## 1. Kịch bản Kiểm tải
- **Số lượng người dùng ảo (VUs):** **50 thí sinh đồng thời** (mỗi thí sinh thực hiện trọn vẹn 1 lượt thi thực tế):
  1. `POST /api/v1/auth/login` (cấp JWT + device fingerprint riêng biệt).
  2. `POST /api/v1/sessions/{id}/attempts/enter` (vào ca thi).
  3. `POST /api/v1/attempts/{id}/start` (khởi tạo đồng hồ máy chủ & đóng băng đề).
  4. `PUT /api/v1/attempts/{id}/answers` × 3 lần (autosave idempotent có `idempotencyKey` & `clientSequence`).
  5. `POST /api/v1/attempts/{id}/heartbeat` (đồng bộ đồng hồ máy chủ).
  6. `POST /api/v1/proctoring/attempts/{id}/events/batch` (gửi lô tín hiệu giám sát trình duyệt).
  7. `POST /api/v1/attempts/{id}/submit` (nộp bài idempotent & chấm điểm tự động ngay).

---

## 2. Kết quả Thực đo (k6 Summary)

| Chỉ tiêu | Ngưỡng mục tiêu | Kết quả thực đo | Đánh giá |
|---|---:|---:|---|
| **Tổng số thí sinh hoàn tất trọn vẹn** | 50 / 50 | **50 / 50 (100%)** | **PASS** |
| **Tổng số kiểm tra nghiệp vụ (`checks`)** | ≥ 98% | **451 / 451 (100.00%)** | **PASS** |
| **Tỷ lệ lỗi HTTP (`http_req_failed`)** | < 2.00% | **0.00% (0 / 514 reqs)** | **PASS** |
| **Độ trễ toàn hệ thống (`http_req_duration`) — Trung vị (P50)** | — | **104.70 ms** | **PASS** |
| **Độ trễ toàn hệ thống (`http_req_duration`) — Trung bình** | — | **195.19 ms** | **PASS** |
| **Độ trễ toàn hệ thống (`http_req_duration`) — P90 / P95** | P95 < 1500 ms | **422.99 ms / 492.76 ms** | **PASS** |
| **Độ trễ Autosave (`exam_autosave_duration`) — P50 / P95** | P95 < 800 ms | **50.28 ms / 313.62 ms** | **PASS** |
| **Độ trễ Nộp bài + Chấm điểm (`exam_submit_duration`) — P50 / P95** | P95 < 1500 ms | **108.57 ms / 439.37 ms** | **PASS** |
| **Thông lượng trung bình (`http_reqs`)** | — | **25.25 req/s** | Ổn định |

---

## 3. Tài nguyên Hệ thống Sau Đợt Tải (`docker stats`)

| Container | CPU % (sau tải) | RAM sử dụng | Giới hạn Prod đề xuất |
|---|---:|---:|---:|
| `examguard-ai-api-1` | 4.22% | **684.9 MiB** | 1536 MiB |
| `examguard-ai-ai-service-1` | 0.16% | **237.3 MiB** | 2048 MiB |
| `examguard-ai-postgres-1` | 0.02% | **172.4 MiB** | 1024 MiB |
| `examguard-ai-minio-1` | 0.06% | **122.8 MiB** | 512 MiB |
| `examguard-ai-redis-1` | 0.48% | **13.9 MiB** | 256 MiB |
| `examguard-ai-web-1` | 0.00% | **10.8 MiB** | 256 MiB |
| `examguard-ai-nginx-1` | 0.00% | **10.7 MiB** | 256 MiB |
| **Tổng cộng toàn stack (7 dịch vụ chính)** | — | **~1.25 GiB** | Khuyến nghị VPS 4 vCPU / 8 GB RAM |

---

## 4. Nhận xét & Giới hạn Quy mô
- Với 50 thí sinh thi đồng thời trên cùng một phòng máy, hệ thống đạt **0% lỗi**, `P95 autosave = 313.6 ms` và `P95 submit + chấm điểm = 439.4 ms`, vượt xa ngưỡng mục tiêu và chỉ tiêu tốn ~1.25 GiB RAM.
- Với các kỳ thi lớn hơn (> 100 thí sinh check-in khuôn mặt cùng 1 giây trên VPS CPU-only), nên tổ chức phân khung giờ check-in lệch 3–5 phút hoặc tăng nhân bản `ai-service` (stateless) phía sau load balancer nội bộ vì bước suy luận `InsightFace buffalo_s` tiêu tốn ~188 ms CPU/ảnh.
