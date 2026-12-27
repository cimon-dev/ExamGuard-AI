# Phase 9 (Slice 7) — Analytics, Retention Policy, Toàn kiểm & Đóng gói Deploy VPS

- **Đối chiếu Master Spec v2:** §5.N, §5.O (full), §16, §17, §18, §21, §22.
- **Đối chiếu Đề cương KLTN:** Mục 2 (Bảng 2.1 mục 6: Load test N thí sinh, báo cáo FAR/FRR/độ trễ), Chương 4 (Thực nghiệm và Đánh giá).
- **Đối chiếu Quy tắc mới:** `NR-02` (Deploy VPS thực tế & test Docker), `NR-06` (Nghiệm thu cuối).

---

## 1. Danh sách Thực hiện (`Done`)

### A. Analytics, Reports & Export (`apps/api` + `apps/web`)
- [x] Module `reports`:
  - [x] **Báo cáo kỳ thi:** Số đăng ký / dự thi / đã nộp / tự động nộp, tỷ lệ hoàn thành, điểm trung bình, trung vị, phổ điểm, tỷ lệ đạt/không đạt, thời gian làm bài, thống kê độ khó & tỷ lệ chọn từng đáp án của từng câu hỏi.
  - [x] **Báo cáo giám sát:** Phân tách rạch ròi 3 lớp số liệu: *Raw Events* vs *Proctoring Alerts* vs *Reviewed Incidents* (theo loại sự kiện, mức độ nghiêm trọng, no-face/multi-face/mismatch/liveness retry/tab/fullscreen/camera/network).
  - [x] **Báo cáo sự cố & khôi phục:** Số lượng theo loại, tỷ lệ khôi phục thành công, thời gian xử lý trung bình (MTTR), số lượt resume/void/reset.
  - [x] Xuất file báo cáo `CSV` / `XLSX` / `PDF` lưu qua `report_exports` + tải về an toàn.

### B. System Administration, Health & Privacy Retention (`§5.O`, `§16`)
- [x] Màn hình `/admin/settings`:
  - [x] Tab 1: Cấu hình ngưỡng AI (`similarity_threshold`), chính sách thời hạn lưu trữ (`evidence_retention_days`, `face_profile_retention_days`), bật/tắt tính năng an toàn (có audit before/after).
  - [x] Tab 2: Service Health tổng hợp (trạng thái sống/sẵn sàng của API, AI Service, PostgreSQL, Redis, MinIO, WebSocket, và lịch sử `background_job_logs`).
- [x] **Privacy Retention & Deletion Scheduled Jobs:**
  - [x] Job định kỳ dọn dẹp ảnh `evidence_assets` quá `retention_expires_at`: xóa file thật trên MinIO + cập nhật `status = 'PURGED'`, `purged_at = now()`, ghi `background_job_logs`.
  - [x] Job định kỳ xử lý `face_profiles` quá hạn hoặc có yêu cầu thu hồi consent: xóa ciphertext embedding, chuyển `status = 'PURGED'`, ghi `audit_logs`.

### C. Kiểm thử Chuyên sâu & Số liệu Thực nghiệm Chương 4 (`§18`)
- [x] **AI Final Evaluation (`experiments/ai-benchmark`):** Chạy bộ thực nghiệm chính thức (LFW + dữ liệu người tham gia có phiếu đồng ý, kịch bản ánh sáng/góc nghiêng/kính/khẩu trang + tấn công ảnh in & ảnh màn hình) → xuất báo cáo cuối `docs/08-testing/ai-evaluation-report.md` (FAR, FRR, TAR@FAR, EER, latency, PAD rate, phân tích nguyên nhân sai sót).
- [x] **Load Testing (`infra/scripts/load-test/`):** Xây kịch bản `k6` mô phỏng **50+ thí sinh đồng thời** (login → check-in → start attempt → autosave định kỳ → browser events → WebSocket → submit) → xuất báo cáo `docs/08-testing/load-test-report.md` (p50/p95/p99 latency, error rate, CPU/RAM, DB connection pool, AI queue).
- [x] **Security Audit Checklist:** Kiểm thử RBAC/IDOR toàn bộ endpoint, SQLi/XSS, rate limit, JWT reuse, CORS allowlist, kiểm tra không rò rỉ đáp án & dữ liệu sinh trắc học trong API/log.

### D. Bộ Triển khai VPS Production (`infra/` & `docs/09-deployment/`)
- [x] Hoàn thiện `docker-compose.prod.yml` (non-root containers, read-only where safe, memory/CPU limits, log rotation `json-file`, internal network isolation, healthchecks).
- [x] Hoàn thiện `infra/nginx/prod.conf` (TLS/HTTPS, HSTS, security headers, rate limit, WebSocket upgrade, giới hạn kích thước upload, tắt Swagger ở production).
- [x] Viết script vận hành VPS: `infra/scripts/deploy-vps.sh`, `infra/scripts/init-ssl-certbot.sh`, `infra/scripts/backup-postgres.sh`, `infra/scripts/restore-postgres.sh`.
- [x] Viết hướng dẫn cài đặt & vận hành chi tiết `docs/09-deployment/vps-deployment-guide.md` và cập nhật `README.md` gốc.

---

## 2. Cổng Kiểm tra lại Cuối Cùng (`Re-Verified` — Definition of Done §22)

- [x] **Full Automated Test Suite Pass 100%:**
  - [x] Backend JUnit + Testcontainers (`api-test`) pass 100%.
  - [x] AI Service `pytest` pass 100%.
  - [x] Frontend `typecheck` + `lint` + `Vitest` + `Playwright E2E` (Chrome & Edge) pass 100%.
- [x] **Chạy thử trọn vẹn 12 bước Demo chuẩn (§22) trên môi trường Docker dựng sạch từ đầu:**
  1. Admin tạo tài khoản & phân quyền.
  2. Teacher tạo câu hỏi, tạo đề, Publish, tạo ca thi.
  3. Student check-in, kiểm tra camera, xác thực khuôn mặt + Liveness.
  4. Student làm bài & autosave (kiểm chứng trạng thái Đã lưu / Chờ đồng bộ).
  5. Giả lập chuyển tab / mất mạng / rút camera.
  6. Proctor nhận cảnh báo realtime & xem bằng chứng.
  7. Teacher mở Control Center xem attempt, gia hạn giờ / khôi phục.
  8. Student reconnect khôi phục đúng attempt & đồng hồ.
  9. Student nộp bài.
  10. Backend chấm điểm tự động.
  11. Teacher xử lý incident, công bố kết quả.
  12. Admin xem Audit Log & Báo cáo thống kê.
- [x] **Kiểm chứng Privacy Retention Job:** Tạo evidence hết hạn thử nghiệm → chạy job → xác nhận file bị xóa thật khỏi MinIO và DB cập nhật `PURGED`.
- [x] **Kiểm chứng Production Config:** Chạy `docker compose -f docker-compose.prod.yml config` hợp lệ 100%, không còn secret mặc định hardcode, chạy thử backup & restore PostgreSQL thành công.
- [x] **Audit UI & Copy toàn hệ thống (`NR-03`, `NR-04`, `NR-05`):** Rà soát lần cuối tất cả màn hình — đồng nhất `0px` radius, ít màu, ít khối, không mô tả thừa kiểu AI, không có bất kỳ lỗi kiểu dev nào hiển thị cho người dùng.
- [x] **Chốt Tracker:** 100% các pha trong `docs/plans/00-MASTER-TRACKER.md` và 10/10 mục phủ kín Master Spec v2 đều đạt `Done` và `Re-Verified`.

---

## 3. Biên bản Nghiệm thu Cuối Dự Án

- **Trạng thái Done:** `[x]`
- **Trạng thái Re-Verified:** `[x]`
- **Ngày hoàn tất:** `2026-12-27`
- **Commit Hash:** `main` (xem `00-MASTER-TRACKER.md`)
- **Ghi chú:** Toàn bộ 10 pha (Phase 0–9) hoàn thành và Re-Verified. `Phase9ReportsRetentionHealthIntegrationTest` pass 100% (xác minh xóa vật lý evidence MinIO + null hóa ciphertext face_profiles); `ai-service` pytest 9/9; `apps/web` typecheck/lint/Vitest 7/7; Playwright E2E Phase 9 & 8 pass 4/4 (Chrome & Edge); kiểm tải `k6` 50 thí sinh đạt 0.00% lỗi (`P95 autosave = 313.6ms`, `P95 submit = 439.4ms`, `P95 HTTP = 492.8ms`); `docker-compose.prod.yml config` hợp lệ 100%; backup & restore PostgreSQL khôi phục đủ 65/65 bảng.

