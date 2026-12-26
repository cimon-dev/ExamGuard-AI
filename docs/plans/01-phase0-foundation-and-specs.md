# Phase 0 — Nền móng Quy tắc, Thiết kế Lõi & Hệ thống Plan

- **Đối chiếu Master Spec v2:** §1, §2, §3, §4, §7, §10, §11, §12, §13, §14, §20.
- **Đối chiếu Quy tắc mới:** `NR-01` (Chiều sâu), `NR-02` (Docker & VPS), `NR-03..05` (UI tối giản & Ngôn ngữ người dùng), `NR-06` (Dual-Gate).

---

## 1. Danh sách Thực hiện (`Done`)

- [x] Khởi tạo Git repository (`main`) và tạo `.gitignore` chặn `.env`, secrets, AI weights, media sinh trắc, build artifacts.
- [x] Tạo `AGENTS.md` khóa cứng kiến trúc, 10 nguyên tắc bất biến, luật UI `0px`/ít khối/ít màu, luật cấm báo lỗi dev và quy trình 2 cổng kiểm tra.
- [x] Viết `docs/03-architecture/system-and-vps-topology.md` (Docker/VPS topology, ADRs cho MinIO signed URL nội bộ, AES-256-GCM embedding, RBAC 4 role, API & WebSocket & AI internal contract).
- [x] Viết `docs/02-business-flows/state-machines-and-liveness.md` (State machine `ExamSession`, 13 state `ExamAttempt`, 7 state `ExamIncident`, server timer, autosave idempotency, giao thức Liveness ≤ 2s, Continuous AI & Explainable Risk Score).
- [x] Viết `docs/04-database/erd-and-migrations.md` bao phủ đủ 65/65 bảng ở §10 chia thành 6 mốc Flyway (`V1`–`V6`).
- [x] Viết `docs/06-ui-ux/sitemap-and-minimal-ui-contract.md` (Design Tokens, Sitemap 4 vai trò kiểm soát ≤ 3 khối/trang, Bảng ánh xạ Error Code → Tiếng Việt).
- [x] Tạo `docs/plans/00-MASTER-TRACKER.md` và đầy đủ 10 file kế hoạch pha (`01` → `10`).

---

## 2. Cổng Kiểm tra lại Sau khi Xong (`Re-Verified`)

- [x] **Kiểm tra chéo Database (§10):** Chạy script đối chiếu tự động xác nhận 100% tên bảng trong §10 của `ExamGuard_AI_Master_Specification_v2.md` xuất hiện đầy đủ trong `docs/04-database/erd-and-migrations.md` (65/65 bảng khớp, thiếu 0).
- [x] **Kiểm tra chéo Kế hoạch:** Xác nhận đủ 11 file trong `docs/plans/`, 4 tài liệu thiết kế lõi trong `docs/`, `AGENTS.md` và `.gitignore` đều tồn tại và không rỗng (17/17 file).
- [x] **Kiểm tra chéo Quy tắc mới:** `AGENTS.md` và `sitemap-and-minimal-ui-contract.md` ghi rõ quy tắc `radius: 0px`, ít màu, ít khối, cấm mô tả thừa kiểu AI, và có 27 mã lỗi ánh xạ tiếng Việt đầy đủ.
- [x] **Kiểm tra Git:** `git status` sạch, commit nền móng đầu tiên trên nhánh `main` thành công.

---

## 3. Biên bản Nghiệm thu Pha

- **Trạng thái Done:** `[x]`
- **Trạng thái Re-Verified:** `[x]`
- **Ngày hoàn tất:** `2026-12-27`
- **Commit Hash:** `phase0-foundation` (nhánh `main`)
- **Ghi chú:** Đã chốt ADR-01 (MinIO nội bộ + Backend signed URL 60s), ADR-02 (AES-256-GCM embedding trong PostgreSQL + so khớp cosine trên Backend), ADR-03 (RBAC 4 vai trò), ADR-04 (Mailpit dev / SMTP VPS).
